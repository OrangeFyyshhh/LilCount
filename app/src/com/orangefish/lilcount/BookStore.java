package com.orangefish.lilcount;

import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * books/ 落盘布局、指纹、路径规范化、列表/读章/删除/清理/MIME（spec B §2.2 / §3.8 / §3.9）。
 * 正文只按章从 filesDir 读，不整本进内存。
 */
public final class BookStore {

    static final String ID_RE = "^b[0-9a-f]{8,24}$";
    static final String HREF_RE = "^c[1-9][0-9]{0,4}$";
    private static boolean cleaned;

    /** 块级标签：解析时记 .idx 的边界，也是 readChapter 的切点（两侧必须同一套） */
    static final List<String> BLOCK = Arrays.asList("p", "div", "h1", "h2", "h3", "h4", "h5", "h6",
            "blockquote", "ul", "ol", "li", "dl", "dt", "dd", "figure", "figcaption", "table",
            "thead", "tbody", "tr", "td", "th", "caption");

    private BookStore() {
    }

    static File dir(Context c) {
        return new File(c.getFilesDir(), "books");
    }

    static boolean isBlock(String name) {
        return name != null && BLOCK.contains(name.toLowerCase(Locale.US));
    }

    /** 块级开标签（切点与 .idx 只能落在这些位置上） */
    private static boolean isBlockOpen(String s, int i, int j) {
        int k = i + 1;
        if (k >= j) return false;
        char c = s.charAt(k);
        if (c == '/' || c == '!' || c == '?') return false;
        return isBlock(tagName(s, i, j));
    }

    /** "b" + sha256(size ‖ 首 64KB ‖ 尾 64KB) 前 12 位小写 hex */
    static String fingerprint(File f) {
        RandomAccessFile raf = null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            long size = f.length();
            byte[] buf = new byte[8];
            long v = size;
            for (int i = 7; i >= 0; i--) {
                buf[i] = (byte) (v & 0xff);
                v >>>= 8;
            }
            md.update(buf);
            byte[] chunk = new byte[65536];
            raf = new RandomAccessFile(f, "r");
            int n = raf.read(chunk, 0, (int) Math.min(chunk.length, size));
            if (n > 0) md.update(chunk, 0, n);
            long tail = Math.min(chunk.length, size);
            raf.seek(size - tail);
            n = raf.read(chunk, 0, (int) tail);
            if (n > 0) md.update(chunk, 0, n);
            byte[] h = md.digest();
            StringBuilder b = new StringBuilder("b");
            for (int i = 0; i < 6; i++) {
                b.append(Character.forDigit((h[i] >> 4) & 0xf, 16));
                b.append(Character.forDigit(h[i] & 0xf, 16));
            }
            return b.toString();
        } catch (Exception e) {
            return null;
        } finally {
            if (raf != null) try { raf.close(); } catch (IOException ignored) { }
        }
    }

    /** baseDir = 包内基准目录（OPF 所在目录，包根为 ""）；返回规范化后的包内路径，null = 拒绝 */
    static String normalize(String baseDir, String href) {
        if (href == null) return null;
        String s = href;
        int cut = s.indexOf('#');
        if (cut >= 0) s = s.substring(0, cut);
        cut = s.indexOf('?');
        if (cut >= 0) s = s.substring(0, cut);
        s = percentDecode(s);
        if (s == null) return null;
        if (s.startsWith("/") || s.indexOf('\\') >= 0) return null;
        int colon = s.indexOf(':');
        int slash = s.indexOf('/');
        if (colon >= 0 && (slash < 0 || colon < slash)) return null; // 盘符 / http: / data:
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch < 0x20 || ch == 0x7f) return null;
        }
        String joined = (baseDir == null || baseDir.isEmpty()) ? s : baseDir + "/" + s;
        ArrayList<String> out = new ArrayList<>();
        for (String p : joined.split("/")) {
            if (p.isEmpty() || ".".equals(p)) continue;
            if ("..".equals(p)) {
                if (out.isEmpty()) return null;
                out.remove(out.size() - 1);
                continue;
            }
            out.add(p);
        }
        if (out.isEmpty()) return null;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < out.size(); i++) {
            if (i > 0) b.append('/');
            b.append(out.get(i));
        }
        return b.toString();
    }

    /** URL 名 → 书内文件；只允许 cover 或 res/ 开头，且必须仍在书目录内 */
    static File resolve(File bookDir, String name) {
        if (name == null) return null;
        if (!"cover".equals(name) && !name.startsWith("res/")) return null;
        if (name.indexOf("..") >= 0 || name.indexOf('\\') >= 0 || name.startsWith("/")) return null;
        try {
            // 封面存在 res/cover（BookParser.copyCover），URL 名仍叫 cover（spec §3.10 Q3）
            File f = new File(bookDir, "cover".equals(name) ? "res/cover" : name);
            String root = bookDir.getCanonicalPath() + File.separator;
            if (!f.getCanonicalPath().startsWith(root)) return null;
            return f.isFile() ? f : null;
        } catch (IOException e) {
            return null;
        }
    }

    static String listJson(Context c) {
        if (!cleaned) {
            cleaned = true;
            cleanup(c); // 冷启动首次用到的清理（spec §3.2）
        }
        JSONArray out = new JSONArray();
        File[] kids = dir(c).listFiles();
        if (kids != null) {
            Arrays.sort(kids);
            for (File k : kids) {
                if (!k.isDirectory() || k.getName().startsWith(".")) continue;
                JSONObject doc = readDoc(new File(k, "book.json"));
                if (doc != null) out.put(doc);
            }
        }
        return out.toString();
    }

    static String readChapterJson(Context c, String id, String href, int offset, int limit) {
        if (id == null || !id.matches(ID_RE) || href == null || !href.matches(HREF_RE)) return null;
        if (limit < 1) limit = 1;
        if (limit > 200_000) limit = 200_000;
        File bookDir = new File(dir(c), id);
        JSONObject doc = readDoc(new File(bookDir, "book.json"));
        if (doc == null) return null;
        int chapterChars = -1;
        JSONArray chapters = doc.optJSONArray("chapters");
        for (int i = 0; chapters != null && i < chapters.length(); i++) {
            JSONObject ch = chapters.optJSONObject(i);
            if (ch != null && href.equals(ch.optString("href"))) {
                chapterChars = ch.optInt("chars");
                break;
            }
        }
        if (chapterChars < 0) return null;
        if (offset < 0 || offset >= chapterChars) {
            // 纯图片章 chars 恒为 0：唯一例外——本章 chars == 0 且 offset == 0 时继续往下读（§3.9）
            if (chapterChars > 0 || offset != 0) return emptyChapter();
        }
        File htmlFile = new File(bookDir, href + ".html");
        File idxFile = new File(bookDir, href + ".idx");
        String body = readText(htmlFile);
        if (body == null) return chapterChars == 0 ? emptyChapter() : null; // 真·空章：空对象而不是失败
        int[][] marks = srcMarks(idxFile);
        if (badIdx(marks)) { // 缺失 / 空数组 / src 非严格递增：同一类损坏，重建一次（S4d R2-3）
            rebuildIdx(idxFile, body);
            marks = srcMarks(idxFile);
        }
        int[] slice = slice(body, marks, offset, limit); // 已读的 body/marks 直接复用（不重读整章）
        int start = marks == null ? offset : srcAt(marks, offset);
        int to = slice[1] < 0 ? body.length() : Math.min(slice[1], body.length());
        int from = Math.min(slice[0], to);
        String text = body.substring(from, to);
        try {
            JSONObject out = new JSONObject();
            out.put("start", start);
            out.put("text", text);
            out.put("images", images(text, id));
            out.put("chars", walk(text, 0, 0)[1]);
            return out.toString();
        } catch (Exception e) {
            return null;
        }
    }

    static boolean delete(Context c, String id) {
        if (id == null || !id.matches(ID_RE)) return false;
        return rmrf(new File(dir(c), id));
    }

    static void cleanup(Context c) {
        File root = dir(c);
        File[] kids = root.listFiles();
        if (kids == null) return;
        for (File k : kids) {
            if (".in".equals(k.getName())) {
                File[] ins = k.listFiles();
                if (ins != null) for (File f : ins) rmrf(f);
            } else if (k.isDirectory() && !(new File(k, "book.json")).isFile()) {
                rmrf(k);
            }
        }
    }

    /** 嗅前 12 字节定 MIME（.t/ 里的缓存没有扩展名） */
    static String mimeOf(File f) {
        InputStream in = null;
        try {
            byte[] b = new byte[12];
            in = new FileInputStream(f);
            int n = in.read(b);
            if (n >= 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') return "image/png";
            if (n >= 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) return "image/jpeg";
            if (n >= 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') return "image/gif";
            if (n >= 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F'
                    && b[8] == 'W' && b[9] == 'E' && b[10] == 'B' && b[11] == 'P') return "image/webp";
            String head = new String(b, 0, Math.max(n, 0), "UTF-8").trim().toLowerCase(Locale.US);
            if (head.startsWith("<svg") || head.startsWith("<?xml")) return "image/svg+xml";
            return "application/octet-stream";
        } catch (IOException e) {
            return "application/octet-stream";
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    /** cN.idx：每行 "src\thtml"；返回 {start, end} 两个 HTML 下标（end = -1 表示到章尾） */
    static int[] sliceBySrc(File idx, File html, int offset, int limit) {
        String body = readText(html);
        if (body == null) return null;
        return slice(body, srcMarks(idx), offset, limit);
    }

    /** 同 sliceBySrc，但复用已读的章 HTML 与 .idx（readChapterJson 用它，每块只读一次文件） */
    private static int[] slice(String body, int[][] marks, int offset, int limit) {
        int from = 0;
        int at = -1;
        if (marks != null && marks.length > 0) {
            int lo = 0;
            int hi = marks.length - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                if (marks[mid][0] <= offset) {
                    at = mid;
                    lo = mid + 1;
                } else {
                    hi = mid - 1;
                }
            }
            if (at < 0) at = 0;
            from = Math.min(marks[at][1], body.length());
        }
        // 预算从 offset 计：start..offset 这段本来就属于本次请求，否则向上补块会留永久缺口（S4c C2）
        int budget = limit + (at < 0 ? 0 : Math.max(0, offset - marks[at][0]));
        int[] w = walk(body, from, budget);
        int end = w[0];
        // 切点之后到章尾若没有任何源字符（只剩纯 <img> / 空标签），并入本次切片（S4d R2-1）
        if (end >= 0 && walk(body, end, 0)[1] == 0) end = -1;
        return new int[]{from, end};
    }

    /* ---------------- 内部 ---------------- */

    /** MainActivity.startImport 的干活部分：拷到 books/.in → 解析 → 返回 __bookImported 的 JSON */
    static String importFrom(Context c, Uri uri, BookParser.Progress cb) {
        cleanup(c); // 每次导入开始时清 .in/* 与无 book.json 的目录（spec §3.2）
        File tmp = new File(dir(c), ".in/" + System.currentTimeMillis() + ".bin");
        try {
            String[] meta = query(c, uri);
            String name = meta[0] == null || meta[0].isEmpty() ? "book.txt" : meta[0];
            long size = -1;
            try {
                size = Long.parseLong(meta[1]);
            } catch (Exception ignored) { }
            // §3.2：空间检查读的是 books/ 的可用空间，目录不存在时 getUsableSpace() 为 0，
            // 所以先建 .in/（连带 books/），再判「SIZE 超上限不拷贝 / 空间不足 nospace」
            if (!tmp.getParentFile().isDirectory()) tmp.getParentFile().mkdirs();
            long max = BookParser.precheck(size, name, dir(c));
            InputStream in = c.getContentResolver().openInputStream(uri);
            if (in == null) throw new IOException("open");
            OutputStream out = new FileOutputStream(tmp);
            long n = 0;
            int last = -1;
            try {
                byte[] buf = new byte[65536];
                for (int r; (r = in.read(buf)) > 0; ) {
                    out.write(buf, 0, r);
                    n += r;
                    // SIZE 未知（-1）：流计数到本格式上限即中断，finally 删临时文件（§3.2）
                    if (size <= 0 && n > max) throw BookParser.tooLarge(name);
                    int pct = size > 0 ? (int) Math.min(30, n * 30 / size) : (n > 0 ? 15 : 0);
                    if (pct != last && cb != null) {
                        last = pct;
                        cb.onProgress("copy", pct);
                    }
                }
            } finally {
                try { in.close(); } catch (IOException ignored) { }
                out.close();
            }
            JSONObject r = BookParser.importBook(tmp, name, dir(c), cb);
            return "{\"ok\":true,\"reused\":" + r.optBoolean("reused")
                    + ",\"doc\":" + r.getJSONObject("doc") + "}";
        } catch (BookParser.ImportException e) {
            return "{\"ok\":false,\"error\":" + JSONObject.quote(e.code)
                    + ",\"message\":" + JSONObject.quote(e.getMessage()) + "}";
        } catch (Throwable t) {
            return "{\"ok\":false,\"error\":\"io\",\"message\":\"读取失败，请重试。\"}";
        } finally {
            tmp.delete();
        }
    }

    static JSONObject readDoc(File f) {
        String s = readText(f);
        if (s == null) return null;
        try {
            return new JSONObject(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static String[] query(Context c, Uri uri) {
        String[] v = new String[]{null, "-1"};
        Cursor cur = null;
        try {
            cur = c.getContentResolver().query(uri, null, null, null, null);
            if (cur != null && cur.moveToFirst()) {
                int i = cur.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (i >= 0) v[0] = cur.getString(i);
                i = cur.getColumnIndex(OpenableColumns.SIZE);
                if (i >= 0 && !cur.isNull(i)) v[1] = String.valueOf(cur.getLong(i));
            }
        } catch (Throwable ignored) {
        } finally {
            if (cur != null) cur.close();
        }
        return v;
    }

    private static String emptyChapter() {
        return "{\"start\":0,\"text\":\"\",\"images\":[],\"chars\":0}";
    }

    private static int[][] srcMarks(File idxf) {
        String s = readText(idxf);
        if (s == null) return null;
        ArrayList<int[]> out = new ArrayList<>();
        int i = 0;
        while (i < s.length()) {
            int e = s.indexOf('\n', i);
            if (e < 0) e = s.length();
            int t = s.indexOf('\t', i);
            if (t > i && t < e) {
                int a = parseInt(s.substring(i, t));
                int b = parseInt(s.substring(t + 1, e));
                if (a >= 0 && b >= 0) out.add(new int[]{a, b});
            }
            i = e + 1;
        }
        return out.toArray(new int[out.size()][]);
    }

    private static int srcAt(int[][] marks, int offset) {
        int at = -1;
        int lo = 0;
        int hi = marks.length - 1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (marks[mid][0] <= offset) {
                at = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return at < 0 ? 0 : marks[at][0];
    }

    /**
     * .idx 不可用：缺失（null）、空数组、`src` 非严格递增。
     * 写 .idx 时已按同一 `src` 去重（S4c C1），所以新写的索引必然严格递增；非递增只可能是旧数据或损坏。
     */
    private static boolean badIdx(int[][] marks) {
        if (marks == null || marks.length == 0) return true;
        for (int i = 1; i < marks.length; i++) {
            if (marks[i][0] <= marks[i - 1][0]) return true;
        }
        return false;
    }

    /**
     * .idx 缺失时按块级开标签补一份（旧书只走一次）。
     * 口径必须与 sanitize 写出的 .idx 一致：同一 src 只留首条（不要求 src > 0），首条非 0 时补 "0\t0"。
     */
    private static void rebuildIdx(File idxf, String body) {
        ArrayList<int[]> marks = new ArrayList<>();
        int src = 0;
        int i = 0;
        while (i < body.length()) {
            char ch = body.charAt(i);
            if (ch == '<') {
                int j = body.indexOf('>', i);
                if (j < 0) break;
                if (isBlockOpen(body, i, j)
                        && (marks.isEmpty() || marks.get(marks.size() - 1)[0] != src)) {
                    marks.add(new int[]{src, i});
                }
                i = j + 1;
            } else {
                int[] e = step(body, i);
                src += e[1];
                i = e[0];
            }
        }
        StringBuilder b = new StringBuilder();
        // 与 BookParser.flushChapter 写 .idx 的规则逐字对应（首条补 "0\t0"、每行 "src\thtml"）
        if (marks.isEmpty() || marks.get(0)[0] != 0) b.append(0).append('\t').append(0).append('\n');
        for (int k = 0; k < marks.size(); k++) {
            b.append(marks.get(k)[0]).append('\t').append(marks.get(k)[1]).append('\n');
        }
        try {
            FileOutputStream out = new FileOutputStream(idxf);
            try {
                out.write(b.toString().getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (IOException ignored) {
        }
    }

    /** 从 from 起按源字符累计到 limit 后的下一个块级边界；返回 {结束下标, 累计源字符}，end=-1 表示到章尾 */
    private static int[] walk(String s, int from, int limit) {
        int i = from;
        int count = 0;
        int n = s.length();
        while (i < n) {
            char c = s.charAt(i);
            if (c == '<') {
                int j = s.indexOf('>', i);
                if (j < 0) break;
                if (limit > 0 && count >= limit && isBlockOpen(s, i, j)) return new int[]{i, count};
                i = j + 1;
            } else {
                int[] e = step(s, i);
                count += e[1];
                i = e[0];
            }
        }
        return new int[]{-1, count};
    }

    /** 单个"源字符"在 HTML 里的长度：实体算 1，代理对算 1 */
    private static int[] step(String s, int i) {
        char c = s.charAt(i);
        if (c == '&') {
            int semi = s.indexOf(';', i + 1);
            if (semi > i + 1 && semi - i <= 10) {
                boolean ok = true;
                for (int k = i + 1; k < semi; k++) {
                    char ch = s.charAt(k);
                    if (!(Character.isLetterOrDigit(ch) || ch == '#')) {
                        ok = false;
                        break;
                    }
                }
                if (ok) return new int[]{semi + 1, 1};
            }
            return new int[]{i + 1, 1};
        }
        if (Character.isHighSurrogate(c) && i + 1 < s.length() && Character.isLowSurrogate(s.charAt(i + 1))) {
            return new int[]{i + 2, 1};
        }
        return new int[]{i + 1, 1};
    }

    private static String tagName(String s, int i, int j) {
        int k = i + 1;
        while (k < j && (s.charAt(k) == '/' || s.charAt(k) == ' ')) k++;
        int e = k;
        while (e < j && !isSpace(s.charAt(e)) && s.charAt(e) != '/' && s.charAt(e) != '>') e++;
        String name = s.substring(k, Math.min(e, j)).toLowerCase(Locale.US);
        int c = name.indexOf(':');
        return c >= 0 ? name.substring(c + 1) : name;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    private static JSONArray images(String text, String id) {
        JSONArray arr = new JSONArray();
        String prefix = "https://appassets.local/book/" + id + "/";
        int i = 0;
        while (true) {
            i = text.indexOf("<img", i);
            if (i < 0) break;
            int e = text.indexOf('>', i);
            if (e < 0) break;
            String tag = text.substring(i, e);
            String src = attrOf(tag, "src");
            if (src != null && src.startsWith(prefix)) {
                try {
                    JSONObject im = new JSONObject();
                    // name 是书内相对名，不带正文图 URL 上的 ?w=1280（spec §2.1 / 6j）
                    String name = src.substring(prefix.length());
                    int q = name.indexOf('?');
                    if (q >= 0) name = name.substring(0, q);
                    im.put("name", name);
                    im.put("w", intOf(attrOf(tag, "width")));
                    im.put("h", intOf(attrOf(tag, "height")));
                    arr.put(im);
                } catch (Exception ignored) { }
            }
            i = e;
        }
        return arr;
    }

    private static String attrOf(String tag, String key) {
        int i = tag.indexOf(" " + key + "=\"");
        if (i < 0) return null;
        int s = i + key.length() + 3;
        int e = tag.indexOf('"', s);
        return e < 0 ? null : tag.substring(s, e);
    }

    private static int intOf(String s) {
        if (s == null) return 0;
        int v = parseInt(s);
        return v < 0 ? 0 : v;
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Exception e) {
            return -1;
        }
    }

    static String readText(File f) {
        if (!f.isFile()) return null;
        long len = f.length();
        if (len <= 0 || len > (16L << 20)) return null;
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) len);
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (IOException e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private static boolean rmrf(File f) {
        if (f == null || !f.exists()) return true;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) rmrf(k);
        }
        return f.delete();
    }

    private static String percentDecode(String s) {
        if (s.indexOf('%') < 0) return s;
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try {
            for (int i = 0; i < s.length(); ) {
                char ch = s.charAt(i);
                if (ch == '%' && i + 2 < s.length()) {
                    int hi = Character.digit(s.charAt(i + 1), 16);
                    int lo = Character.digit(s.charAt(i + 2), 16);
                    if (hi >= 0 && lo >= 0) {
                        bo.write((hi << 4) | lo);
                        i += 3;
                        continue;
                    }
                }
                String one = String.valueOf(ch);
                if (Character.isHighSurrogate(ch) && i + 1 < s.length()) {
                    one = s.substring(i, i + 2);
                    i++;
                }
                byte[] b = one.getBytes("UTF-8");
                bo.write(b, 0, b.length);
                i++;
            }
            return bo.toString("UTF-8");
        } catch (IOException e) {
            return null;
        }
    }
}
