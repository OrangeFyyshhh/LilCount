package com.orangefish.lilcount;

import android.graphics.BitmapFactory;
import android.os.SystemClock;

import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** TXT / EPUB → BookDoc + 章文件 + .idx + 资源（spec B §3） */
public final class BookParser {

    public interface Progress { void onProgress(String phase, int pct); }

    public static class ImportException extends Exception {
        public final String code;

        public ImportException(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    public static final long MAX_TXT = 32L << 20;
    public static final long MAX_EPUB = 80L << 20;
    public static final int  MAX_CHAPTER_CHARS = 100_000;
    public static final int  FALLBACK_CHUNK = 20_000;

    private static final Charset UTF8 = StandardCharsets.UTF_8;
    private static final Charset GB = Charset.forName("GB18030");
    private static final String MSG_IO = "读取失败，请重试。";
    private static final String MSG_TXT_BIG = "这本 TXT 超过 32 MB，暂不支持。";
    private static final String MSG_EPUB_BIG = "这本书超过 80 MB，暂不支持。";
    private static final String MSG_DRM = "这本书带版权保护（DRM），暂不支持。";
    private static final String MSG_NOT_EPUB = "这个 EPUB 文件不完整（缺少 mimetype）。";
    private static final String MSG_BAD_ZIP = "这本书的压缩包已损坏。";
    private static final String MSG_NOSPACE = "手机空间不足，导入失败。";
    private static final String MSG_TIMEOUT = "解析超时，请换一本或重试。";

    /** 标题行：≤60 字符且整行匹配（spec §3.5） */
    private static final Pattern HEAD = Pattern.compile(
            "^(?:第[0-9零一二三四五六七八九十百千万两]+[章节回卷集部篇]|Chapter\\s+[0-9IVXLC]+"
                    + "|楔子|引子|序章|序言|前言|序|尾声|后记|番外)(?:[\\s:：·\\-—].{0,38})?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

    private static final List<String> KEEP = Arrays.asList(("p div br hr h1 h2 h3 h4 h5 h6 em i strong b u s del ins "
            + "sub sup small span blockquote ul ol li dl dt dd figure figcaption img a ruby rt rp "
            + "table thead tbody tr td th caption").split(" "));
    private static final List<String> DROP = Arrays.asList(("head title script style iframe object embed form input button select "
            + "textarea svg math video audio canvas noscript template link meta").split(" "));
    private static final List<String> VOID = Arrays.asList("area base br col embed hr img input link meta param source track wbr".split(" "));
    private static final List<String> STYLE = Arrays.asList(("font-style font-weight text-align text-indent "
            + "text-decoration list-style-type margin-top margin-bottom margin-left margin-right padding-left "
            + "break-before break-after").split(" "));

    /** 兜底输入用：DROP 元素的整段内容（`(?is)` = 大小写不敏感 + DOTALL）与自闭合/未闭合标签本身 */
    private static final Pattern DROP_BLOCK = Pattern.compile(
            "(?is)<\\s*(" + dropNames() + ")\\b[^>]*>.*?<\\s*/\\s*\\1\\s*>");
    private static final Pattern DROP_TAG = Pattern.compile(
            "(?is)<\\s*/?\\s*(?:" + dropNames() + ")\\b[^>]*>");

    private static String dropNames() {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < DROP.size(); i++) {
            if (i > 0) b.append('|');
            b.append(DROP.get(i));
        }
        return b.toString();
    }

    /**
     * 兜底输入用：截断到第一个未闭合的 DROP 开标签（未闭合的 script / style 会把后面的正文漏出来，S4d R2-2）。
     * 名单复用主循环的 DROP / VOID，扫描方式与主循环一致（不另写一份正则清单）。
     */
    private static String cutUnclosedDrop(String s) {
        int cut = -1;
        int depth = 0;
        int i = 0;
        while (i < s.length()) {
            int j = s.indexOf('<', i);
            if (j < 0) break;
            int k = s.indexOf('>', j + 1);
            if (k < 0) break;
            String raw = s.substring(j + 1, k).trim();
            i = k + 1;
            if (raw.isEmpty() || raw.startsWith("!") || raw.startsWith("?")) continue;
            boolean close = raw.charAt(0) == '/';
            String body = close ? raw.substring(1).trim() : raw;
            boolean self = body.endsWith("/");
            int e = 0;
            while (e < body.length() && !isSpace(body.charAt(e)) && body.charAt(e) != '/') e++;
            String name = local(body.substring(0, e)).toLowerCase(Locale.US);
            if (!DROP.contains(name)) continue;
            if (close) {
                if (depth > 0 && --depth == 0) cut = -1;
            } else if (!self && !VOID.contains(name)) {
                if (depth == 0) cut = j;
                depth++;
            }
        }
        return cut < 0 ? s : s.substring(0, cut);
    }

    /** 单个 ZIP 条目与整次导入的实际解压字节上限（不信元数据；spec §3.3 附加） */
    private static final long MAX_ENTRY = 32L << 20;
    private static final long MAX_UNZIP = 400L << 20;

    /** 单次导入的 60s 截止（同一时刻只允许一个导入） */
    private static long deadline;
    /** 本次导入已解压的实际字节总数（parseEpub 开头清零） */
    private static long unzipTotal;
    /** 当前导入章的图片落盘目录（sanitize 签名里没有 outDir，spec B §8.2） */
    private static File resDir;

    private BookParser() {
    }

    /**
     * §3.2 / §3.3 前置检查（importFrom 在拷贝前调）：SIZE 已知超上限 → 直接拒；
     * 剩余空间 < size×2+32MB → nospace。返回拷贝计数的上限字节数。
     */
    static long precheck(long size, String name, File booksDir) throws ImportException {
        boolean txt = name != null && name.toLowerCase(Locale.US).endsWith(".txt");
        long max = txt ? MAX_TXT : MAX_EPUB;
        if (size > max) throw new ImportException("too_large", txt ? MSG_TXT_BIG : MSG_EPUB_BIG);
        if (size > 0 && booksDir.getUsableSpace() < size * 2 + (32L << 20)) {
            throw new ImportException("nospace", MSG_NOSPACE);
        }
        return max;
    }

    /** SIZE 未知时的流计数中断：按扩展名给 too_large（文案与 importBook 同源） */
    static ImportException tooLarge(String name) {
        boolean txt = name != null && name.toLowerCase(Locale.US).endsWith(".txt");
        return new ImportException("too_large", txt ? MSG_TXT_BIG : MSG_EPUB_BIG);
    }

    static JSONObject importBook(File src, String srcName, File booksDir, Progress cb) throws ImportException {
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            throw new ImportException("io", MSG_IO); // 解析不得在主线程（spec §3.3）
        }
        if (src == null || !src.isFile()) throw new ImportException("io", MSG_IO);
        String name = srcName == null ? "" : srcName;
        String lower = name.toLowerCase(Locale.US);
        boolean epub = lower.endsWith(".epub");
        if (!epub && !lower.endsWith(".txt")) epub = sniffZip(src);
        if (src.length() > (epub ? MAX_EPUB : MAX_TXT)) {
            throw new ImportException("too_large", epub ? MSG_EPUB_BIG : MSG_TXT_BIG);
        }
        String id = BookStore.fingerprint(src);
        if (id == null) throw new ImportException("io", MSG_IO);
        JSONObject done = BookStore.readDoc(new File(new File(booksDir, id), "book.json"));
        if (done != null) {
            if (cb != null) cb.onProgress("commit", 100);
            return wrap(done, true);
        }
        File work = new File(new File(booksDir, ".in"), "w" + System.currentTimeMillis());
        deadline = SystemClock.uptimeMillis() + 60_000L;
        try {
            if (!work.isDirectory() && !work.mkdirs()) throw new ImportException("nospace", MSG_NOSPACE);
            JSONObject doc = new JSONObject();
            put(doc, "id", id);
            String stem = stripExt(name);
            put(doc, "title", stem.isEmpty() ? "未命名" : stem);
            put(doc, "author", "");
            put(doc, "fmt", epub ? "epub" : "txt");
            put(doc, "cover", JSONObject.NULL);
            if (epub) parseEpub(src, work, cb, doc);
            else parseTxt(src, work, cb, doc);
            JSONArray chs = doc.getJSONArray("chapters");
            int total = 0;
            for (int i = 0; i < chs.length(); i++) total += chs.getJSONObject(i).getInt("chars");
            put(doc, "totalChars", total);
            writeFile(new File(work, "book.json"), doc.toString().getBytes(UTF8));
            File target = new File(booksDir, id);
            if (target.exists()) rmrf(target);
            if (!work.renameTo(target)) throw new ImportException("io", MSG_IO);
            if (cb != null) cb.onProgress("commit", 100);
            return wrap(doc, false);
        } catch (ImportException e) {
            throw e;
        } catch (Exception e) {
            throw new ImportException("io", MSG_IO);
        } finally {
            if (work.exists()) rmrf(work);
        }
    }

    private static void put(JSONObject o, String k, Object v) throws ImportException {
        try {
            o.put(k, v);
        } catch (Exception e) {
            throw new ImportException("io", MSG_IO);
        }
    }

    private static JSONObject wrap(JSONObject doc, boolean reused) throws ImportException {
        JSONObject o = new JSONObject();
        put(o, "doc", doc);
        put(o, "reused", reused);
        return o;
    }

    /* ---------------- TXT ---------------- */

    private static void parseTxt(File src, File outDir, Progress cb, JSONObject doc) throws ImportException {
        String text = decodeText(src);
        if (text == null || text.trim().isEmpty()) throw new ImportException("io", MSG_IO);
        // 标题行：48 行一批，累计超过 2s 就停止匹配，余下按 FALLBACK_CHUNK 兜底
        ArrayList<Integer> headLine = new ArrayList<>();
        ArrayList<String> headText = new ArrayList<>();
        long t0 = SystemClock.uptimeMillis();
        boolean stopped = false;
        int line = 0;
        for (int i = 0; i <= text.length(); ) {
            int j = text.indexOf('\n', i);
            if (j < 0) j = text.length();
            if (!stopped && (line & 1023) == 0 && SystemClock.uptimeMillis() - t0 > 2000) stopped = true;
            if (!stopped) {
                String t = text.substring(i, j).trim();
                if (!t.isEmpty() && t.length() <= 60 && HEAD.matcher(t).matches()) {
                    headLine.add(line);
                    headText.add(clip(t));
                }
            }
            line++;
            i = j + 1;
            if (j >= text.length()) break;
        }
        boolean hasHead = !headLine.isEmpty();
        // §3.5：标题匹配累计 > 2s 已停正则时，余下按 FALLBACK_CHUNK 兜底（不能再用 100k 切「标题章」）
        int limit = (hasHead && !stopped) ? MAX_CHAPTER_CHARS : FALLBACK_CHUNK;
        StringBuilder html = new StringBuilder();
        ArrayList<int[]> idx = new ArrayList<>();
        ArrayList<JSONObject> chapters = new ArrayList<>();
        int chars = 0;
        int hp = 0;
        int part = 0;
        int cont = 0;
        boolean started = false;
        String title = "";
        line = 0;
        for (int i = 0; i <= text.length(); ) {
            int j = text.indexOf('\n', i);
            if (j < 0) j = text.length();
            String row = text.substring(i, j).trim();
            if (hp < headLine.size() && headLine.get(hp) == line) {
                if (chars > 0) {
                    flushChapter(chapters, outDir, contStr(title, cont), html, idx, chars);
                }
                html.setLength(0);
                idx.clear();
                chars = 0;
                cont = 0;
                started = true;
                title = headText.get(hp);
                hp++;
            }
            line++;
            i = j + 1;
            if (row.isEmpty()) {
                if (j >= text.length()) break;
                continue;
            }
            for (Seg seg : segments(row)) {
                int segChars = cp(seg.value);
                if (chars > 0 && chars + segChars > limit) {
                    flushChapter(chapters, outDir, contStr(title, cont), html, idx, chars);
                    html.setLength(0);
                    idx.clear();
                    chars = 0;
                    cont++;
                    if (!hasHead) {
                        title = "第 " + (++part) + " 部分";
                        cont = 0;
                    }
                }
                if (!started) {
                    started = true;
                    cont = 0;
                    title = hasHead ? "开篇" : "第 " + (++part) + " 部分";
                }
                idx.add(new int[]{chars, html.length()});
                html.append("<p>").append(esc(seg.value)).append("</p>");
                chars += segChars;
            }
            if ((line & 1023) == 0) {
                if (SystemClock.uptimeMillis() > deadline) throw new ImportException("timeout", MSG_TIMEOUT);
                if (cb != null && text.length() > 0) cb.onProgress("parse", 30 + (int) (62L * i / text.length()));
            }
            if (j >= text.length()) break;
        }
        if (chars > 0) flushChapter(chapters, outDir, contStr(title, cont), html, idx, chars);
        if (chapters.isEmpty()) throw new ImportException("io", MSG_IO);
        JSONArray arr = new JSONArray();
        for (int i = 0; i < chapters.size(); i++) arr.put(chapters.get(i));
        put(doc, "chapters", arr);
        if (cb != null) cb.onProgress("parse", 92);
    }

    private static String contStr(String title, int cont) {
        if (cont == 0) return title;
        return cont == 1 ? title + "（续）" : title + "（续 " + cont + "）";
    }

    /** 单行 > 2,000 字符时在最后的 。！？；… 处切（找不到硬切），每段独立 <p> */
    private static List<Seg> segments(String s) {
        ArrayList<Seg> out = new ArrayList<>();
        int from = 0;
        while (from < s.length()) {
            int to = Math.min(s.length(), from + 2000);
            if (to < s.length()) {
                int cut = -1;
                for (int k = to - 1; k > from; k--) {
                    char c = s.charAt(k);
                    if (c == '。' || c == '！' || c == '？' || c == '；' || c == '…') {
                        cut = k + 1;
                        break;
                    }
                }
                if (cut > from) to = cut;
                if (to < s.length() && Character.isLowSurrogate(s.charAt(to))
                        && Character.isHighSurrogate(s.charAt(to - 1))) to--;
            }
            out.add(new Seg(s.substring(from, to)));
            from = to;
        }
        return out;
    }

    private static final class Seg {
        final String value;

        Seg(String value) {
            this.value = value;
        }
    }

    private static void flushChapter(List<JSONObject> chapters, File outDir, String title,
            StringBuilder html, ArrayList<int[]> idx, int chars) throws ImportException {
        String href = "c" + (chapters.size() + 1);
        writeFile(new File(outDir, href + ".html"), html.toString().getBytes(UTF8));
        StringBuilder b = new StringBuilder();
        if (idx.isEmpty() || idx.get(0)[0] != 0) b.append(0).append('\t').append(0).append('\n');
        for (int i = 0; i < idx.size(); i++) {
            b.append(idx.get(i)[0]).append('\t').append(idx.get(i)[1]).append('\n');
        }
        writeFile(new File(outDir, href + ".idx"), b.toString().getBytes(UTF8));
        try {
            JSONObject ch = new JSONObject();
            ch.put("title", title);
            ch.put("href", href);
            ch.put("chars", chars);
            chapters.add(ch);
        } catch (Exception e) {
            throw new ImportException("io", MSG_IO);
        }
    }

    private static String decodeText(File f) throws ImportException {
        byte[] b = readAll(f);
        if (b == null) throw new ImportException("io", MSG_IO);
        try {
            String text;
            if (b.length >= 3 && (b[0] & 0xff) == 0xef && (b[1] & 0xff) == 0xbb && (b[2] & 0xff) == 0xbf) {
                text = new String(b, 3, b.length - 3, UTF8);
            } else if (b.length >= 2 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xfe) {
                text = new String(b, 2, b.length - 2, StandardCharsets.UTF_16LE);
            } else if (b.length >= 2 && (b[0] & 0xff) == 0xfe && (b[1] & 0xff) == 0xff) {
                text = new String(b, 2, b.length - 2, StandardCharsets.UTF_16BE);
            } else {
                try {
                    text = UTF8.newDecoder()
                            .onMalformedInput(CodingErrorAction.REPORT)
                            .onUnmappableCharacter(CodingErrorAction.REPORT)
                            .decode(ByteBuffer.wrap(b)).toString();
                } catch (CharacterCodingException e) {
                    text = new String(b, GB);
                }
            }
            if (text.indexOf('\r') >= 0) text = text.replace("\r\n", "\n").replace('\r', '\n');
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            return text;
        } catch (Exception e) {
            throw new ImportException("io", MSG_IO);
        }
    }

    /* ---------------- EPUB ---------------- */

    private static void parseEpub(File src, File outDir, Progress cb, JSONObject doc) throws ImportException {
        ZipFile zip = null;
        unzipTotal = 0;
        try {
            zip = new ZipFile(src);
            ZipEntry mt = zip.getEntry("mimetype");
            if (mt == null) throw new ImportException("not_epub", MSG_NOT_EPUB);
            if (!"application/epub+zip".equals(stripBom(new String(readEntry(zip, mt), UTF8)).trim())) {
                throw new ImportException("not_epub", MSG_NOT_EPUB);
            }
            if (zip.getEntry("META-INF/encryption.xml") != null) {
                throw new ImportException("drm", MSG_DRM);
            }
            guardZip(zip);
            String opfPath = findOpf(zip);
            if (opfPath == null) throw new ImportException("bad_zip", MSG_BAD_ZIP);
            String opfDir = dirOf(opfPath);
            Map<String, String[]> manifest = new HashMap<>();
            List<String> spine = new ArrayList<>();
            List<String> spineAll = new ArrayList<>();
            String[] meta = new String[3];
            String tocId = parseOpf(new String(readEntry(zip, entryOf(zip, opfPath)), UTF8),
                    manifest, spine, spineAll, meta);
            if (meta[0] != null && !meta[0].isEmpty()) put(doc, "title", meta[0]);
            if (meta[1] != null) put(doc, "author", meta[1]);
            Map<String, String> nav = new HashMap<>();
            if (tocId != null && manifest.containsKey(tocId)) {
                parseNcx(zip, manifest.get(tocId)[0], opfDir, nav);
            } else {
                for (String[] v : manifest.values()) {
                    if (v[2] != null && v[2].contains("nav")) {
                        parseNavDoc(zip, v[0], opfDir, nav);
                        break;
                    }
                }
            }
            String cover = null;
            if (meta[2] != null && manifest.containsKey(meta[2])) cover = manifest.get(meta[2])[0];
            if (cover == null) {
                for (String[] v : manifest.values()) {
                    if (v[2] != null && v[2].contains("cover-image")) {
                        cover = v[0];
                        break;
                    }
                }
            }
            if (cover != null && copyCover(zip, opfDir, cover, outDir)) put(doc, "cover", "cover");
            resDir = new File(outDir, "res");
            List<String> ids = spine.isEmpty() ? spineAll : spine;
            ArrayList<JSONObject> chapters = new ArrayList<>();
            int total = Math.max(1, ids.size());
            for (int n = 0; n < ids.size(); n++) {
                if (SystemClock.uptimeMillis() > deadline) throw new ImportException("timeout", MSG_TIMEOUT);
                if (cb != null) cb.onProgress("parse", 30 + 62 * (n + 1) / total);
                String[] item = manifest.get(ids.get(n));
                if (item == null || item[0] == null) continue;
                String type = item[1] == null ? "" : item[1];
                if (!type.contains("xhtml") && !type.contains("html")) continue;
                String path = BookStore.normalize(opfDir, item[0]);
                if (path == null) continue;
                ZipEntry ze = entryOf(zip, path);
                if (ze == null) continue;
                String xhtml = new String(readEntry(zip, ze), UTF8);
                ArrayList<JSONObject> imgs = new ArrayList<>();
                ArrayList<int[]> idx = new ArrayList<>();
                int[] chars = new int[1];
                // 章内相对路径以本章所在目录为基准（EPUB 约定），不是 OPF 目录
                String html = sanitize(xhtml, dirOf(path), doc.getString("id"), zip, imgs, idx, chars);
                if (html.isEmpty()) continue;
                String title = nav.get(path);
                if (title == null || title.isEmpty()) title = firstHeading(xhtml);
                if (title == null || title.isEmpty()) title = tagText(xhtml, "title");
                if (title == null || title.isEmpty()) title = "第 " + (chapters.size() + 1) + " 节";
                flushChapter(chapters, outDir, clip(title), new StringBuilder(html), idx, chars[0]);
            }
            if (chapters.isEmpty()) throw new ImportException("bad_zip", MSG_BAD_ZIP);
            JSONArray arr = new JSONArray();
            for (int i = 0; i < chapters.size(); i++) arr.put(chapters.get(i));
            put(doc, "chapters", arr);
            if (cb != null) cb.onProgress("parse", 92);
        } catch (ImportException e) {
            throw e;
        } catch (Throwable t) {
            throw new ImportException("bad_zip", MSG_BAD_ZIP);
        } finally {
            if (zip != null) try { zip.close(); } catch (IOException ignored) { }
        }
    }

    /**
     * 压缩炸弹/超大件防护：条目 ≤ 10,000、单条目 ≤ 32MB、总量 ≤ 400MB。
     * 这里只做元数据快速检查：getSize() <= 0 视为不可信（不自拒绝、不计入总量），
     * 真实上限由 readEntry/copyEntry 的实字节计数（account）硬截断。
     */
    private static void guardZip(ZipFile zip) throws ImportException {
        int count = 0;
        long sum = 0;
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry e = en.nextElement();
            if (++count > 10_000) throw new ImportException("too_large", MSG_EPUB_BIG);
            long s = e.getSize();
            if (s <= 0) continue; // 伪造/未知尺寸：交给实字节计数
            if (s > MAX_ENTRY) throw new ImportException("too_large", MSG_EPUB_BIG);
            sum += s;
            if (sum > MAX_UNZIP) throw new ImportException("too_large", MSG_EPUB_BIG);
        }
    }

    private static String findOpf(ZipFile zip) {
        ZipEntry ce = zip.getEntry("META-INF/container.xml");
        if (ce == null) return null;
        try {
            XmlPullParser p = android.util.Xml.newPullParser();
            p.setInput(new StringReader(new String(readEntry(zip, ce), UTF8)));
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.START_TAG && "rootfile".equals(local(p.getName()))) {
                    String fp = p.getAttributeValue(null, "full-path");
                    if (fp != null) return BookStore.normalize("", fp);
                }
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static String parseOpf(String xml, Map<String, String[]> manifest, List<String> spine,
            List<String> spineAll, String[] meta) throws Exception {
        XmlPullParser p = android.util.Xml.newPullParser();
        p.setInput(new StringReader(xml));
        String toc = null;
        for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
            if (ev != XmlPullParser.START_TAG) continue;
            String n = local(p.getName());
            if ("item".equals(n)) {
                String id = p.getAttributeValue(null, "id");
                if (id != null) {
                    manifest.put(id, new String[]{p.getAttributeValue(null, "href"),
                            p.getAttributeValue(null, "media-type"),
                            p.getAttributeValue(null, "properties")});
                }
            } else if ("spine".equals(n)) {
                toc = p.getAttributeValue(null, "toc");
            } else if ("itemref".equals(n)) {
                String ref = p.getAttributeValue(null, "idref");
                if (ref != null) {
                    spineAll.add(ref);
                    if (!"no".equals(p.getAttributeValue(null, "linear"))) spine.add(ref);
                }
            } else if ("meta".equals(n)) {
                if ("cover".equals(p.getAttributeValue(null, "name"))) {
                    meta[2] = p.getAttributeValue(null, "content");
                }
            } else if ("title".equals(n) && meta[0] == null) {
                meta[0] = collapse(p.nextText());
            } else if ("creator".equals(n) && meta[1] == null) {
                meta[1] = collapse(p.nextText());
            }
        }
        return toc;
    }

    private static void parseNcx(ZipFile zip, String href, String opfDir, Map<String, String> nav) {
        String path = BookStore.normalize(opfDir, href);
        if (path == null) return;
        try {
            ZipEntry ze = entryOf(zip, path);
            if (ze == null) return;
            XmlPullParser p = android.util.Xml.newPullParser();
            p.setInput(new StringReader(new String(readEntry(zip, ze), UTF8)));
            ArrayList<String[]> stack = new ArrayList<>();
            for (int ev = p.getEventType(); ev != XmlPullParser.END_DOCUMENT; ev = p.next()) {
                if (ev == XmlPullParser.START_TAG) {
                    String n = local(p.getName());
                    if ("navPoint".equals(n)) {
                        stack.add(new String[2]);
                    } else if ("content".equals(n) && !stack.isEmpty()) {
                        String[] top = stack.get(stack.size() - 1);
                        if (top[0] == null) top[0] = p.getAttributeValue(null, "src");
                    } else if ("text".equals(n) && !stack.isEmpty()) {
                        String[] top = stack.get(stack.size() - 1);
                        if (top[1] == null) top[1] = collapse(p.nextText());
                    }
                } else if (ev == XmlPullParser.END_TAG && "navPoint".equals(local(p.getName()))
                        && !stack.isEmpty()) {
                    String[] top = stack.remove(stack.size() - 1);
                    if (top[0] == null || top[1] == null) continue;
                    String k = BookStore.normalize(opfDir, top[0]);
                    if (k != null && !nav.containsKey(k)) nav.put(k, top[1]);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private static void parseNavDoc(ZipFile zip, String href, String opfDir, Map<String, String> nav) {
        String path = BookStore.normalize(opfDir, href);
        if (path == null) return;
        try {
            ZipEntry ze = entryOf(zip, path);
            if (ze == null) return;
            String xml = new String(readEntry(zip, ze), UTF8);
            Matcher m = Pattern.compile("<a\\b[^>]*href=\"([^\"]+)\"[^>]*>(.*?)</a>",
                    Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(xml);
            while (m.find()) {
                String k = BookStore.normalize(opfDir, m.group(1));
                String label = collapse(unescape(m.group(2).replaceAll("<[^>]*>", " "))).trim();
                if (k != null && !label.isEmpty() && !nav.containsKey(k)) nav.put(k, label);
            }
        } catch (Exception ignored) {
        }
    }

    private static boolean copyCover(ZipFile zip, String opfDir, String href, File outDir) throws ImportException {
        String path = BookStore.normalize(opfDir, href);
        if (path == null) return false;
        try {
            ZipEntry ze = entryOf(zip, path);
            if (ze == null || ze.getSize() > (8L << 20)) return false;
            File dst = new File(outDir, "res/cover");
            copyEntry(zip, ze, dst);
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(dst.getPath(), o);
            if (o.outWidth > 8192 || o.outHeight > 8192) {
                dst.delete();
                return false;
            }
            return dst.isFile();
        } catch (ImportException e) {
            throw e;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String firstHeading(String xhtml) {
        for (String tag : new String[]{"h1", "h2"}) {
            String t = tagText(xhtml, tag);
            if (t != null && !t.isEmpty()) return t;
        }
        return null;
    }

    private static String tagText(String xml, String tag) {
        Matcher m = Pattern.compile("<" + tag + "\\b[^>]*>(.*?)</" + tag + ">",
                Pattern.CASE_INSENSITIVE | Pattern.DOTALL).matcher(xml);
        if (!m.find()) return null;
        return collapse(unescape(m.group(1).replaceAll("<[^>]*>", " "))).trim();
    }

    /* ---------------- 净化（EPUB 章 → 已净化 HTML + .idx） ---------------- */

    private static String sanitize(String xhtml, String chapterDir, String bookId, ZipFile zip,
            List<JSONObject> imgs, List<int[]> idx, int[] charsOut) throws ImportException {
        StringBuilder out = new StringBuilder();
        ArrayList<String> stack = new ArrayList<>();
        int src = 0;
        int skip = 0;
        int blockStart = 0;
        int n = xhtml.length();
        int i = 0;
        while (i < n) {
            if (xhtml.charAt(i) == '<') {
                int j = xhtml.indexOf('>', i);
                if (j < 0) break;
                String raw = xhtml.substring(i + 1, j).trim();
                i = j + 1;
                if (raw.isEmpty() || raw.startsWith("!") || raw.startsWith("?")) continue;
                boolean close = raw.charAt(0) == '/';
                String body = close ? raw.substring(1).trim() : raw;
                boolean self = body.endsWith("/");
                if (self) body = body.substring(0, body.length() - 1).trim();
                int k = 0;
                while (k < body.length() && !isSpace(body.charAt(k))) k++;
                String name = local(body.substring(0, k)).toLowerCase(Locale.US);
                String attrs = body.substring(Math.min(k, body.length()));
                if (skip > 0) {
                    if (close) {
                        if (DROP.contains(name)) skip--;
                    } else if (DROP.contains(name) && !self && !VOID.contains(name)) {
                        skip++;
                    }
                    continue;
                }
                if (DROP.contains(name)) {
                    if (!close && !self && !VOID.contains(name)) skip = 1;
                    continue;
                }
                if (!KEEP.contains(name)) continue;
                if (close) {
                    int at = stack.lastIndexOf(name);
                    if (at < 0) continue;
                    while (stack.size() > at) out.append("</").append(stack.remove(stack.size() - 1)).append('>');
                    continue;
                }
                if ("img".equals(name)) {
                    String s = attr(attrs, "src");
                    String rel = s == null ? null : BookStore.normalize(chapterDir, s);
                    if (rel == null) continue;
                    ZipEntry ze = entryOf(zip, rel);
                    if (ze == null) continue;
                    try {
                        File dst = new File(resDir, rel);
                        if (!dst.isFile()) copyEntry(zip, ze, dst);
                    } catch (IOException e) {
                        continue;
                    }
                    int[] wh = bounds(new File(resDir, rel));
                    String alt = attr(attrs, "alt");
                    if (alt == null || alt.isEmpty()) alt = "图片";
                    String url = "https://appassets.local/book/" + bookId + "/res/" + rel + "?w=1280";
                    out.append("<img loading=\"lazy\" src=\"").append(escAttr(url))
                            .append("\" alt=\"").append(escAttr(alt)).append('"');
                    // 0×0 = 尺寸未知（SVG / WEBP / GIF / 损坏图）：写 width="0" height="0" 后浏览器不会用内在尺寸
                    // 替换，图永远是 0×0（评审 1.3）。两个都为 0 就不输出这两个属性，交回内在尺寸自适应。
                    if (wh[0] != 0 || wh[1] != 0) {
                        out.append(" width=\"").append(wh[0]).append("\" height=\"").append(wh[1]).append('"');
                    }
                    out.append('>');
                    try {
                        JSONObject im = new JSONObject();
                        im.put("name", "res/" + rel);
                        im.put("w", wh[0]);
                        im.put("h", wh[1]);
                        imgs.add(im);
                    } catch (Exception ignored) { }
                    continue;
                }
                if ("br".equals(name) || "hr".equals(name)) {
                    out.append('<').append(name).append('>');
                    continue;
                }
                boolean block = BookStore.isBlock(name);
                // 同一 src 只留第一条：零文本块（纯 <img> 段）不推进 src，重复条目会让二分跳过整段（S4c C1）
                if (block && (idx.isEmpty() || idx.get(idx.size() - 1)[0] != src)) {
                    idx.add(new int[]{src, out.length()});
                }
                stack.add(name);
                out.append('<').append(name);
                if ("a".equals(name)) {
                    String h = attr(attrs, "href");
                    if (h != null && h.startsWith("#")) out.append(" href=\"").append(escAttr(h)).append('"');
                }
                out.append(styleAttr(attrs)).append('>');
                if (block) blockStart = out.length();
                continue;
            }
            int j = xhtml.indexOf('<', i);
            if (j < 0) j = n;
            if (skip > 0) {
                i = j;
                continue;
            }
            String t = collapse(unescape(xhtml.substring(i, j)));
            i = j;
            if (t.trim().isEmpty()) {
                if (out.length() == blockStart) continue;
            } else if (out.length() == blockStart) {
                int lead = 0;
                while (lead < t.length() && t.charAt(lead) == ' ') lead++;
                t = t.substring(lead);
            }
            if (t.isEmpty()) continue;
            src += cp(t);
            out.append(esc(t));
        }
        while (!stack.isEmpty()) out.append("</").append(stack.remove(stack.size() - 1)).append('>');
        if (src == 0 && out.length() == 0 && !xhtml.trim().isEmpty()) {
            // 不良构兜底：只在确实什么都没产出时启用（纯图片章已写出 <img>，这里 out 必为空，不会清掉图片）；
            // 输入先剥掉 DROP 元素的整段内容，head / title / script 的文本不得漏进正文
            out.setLength(0); // 条件已保证 out 为空：防御性保留，不清任何已产出的内容
            idx.clear();
            String kept = DROP_TAG.matcher(DROP_BLOCK.matcher(cutUnclosedDrop(xhtml)).replaceAll(" ")).replaceAll(" ");
            for (String row : unescape(kept.replaceAll("<[^>]*>", "\n")).split("\n")) {
                String t = collapse(row).trim();
                if (t.isEmpty()) continue;
                idx.add(new int[]{src, out.length()});
                out.append("<p>").append(esc(t)).append("</p>");
                src += cp(t);
            }
        }
        charsOut[0] = src;
        return out.toString();
    }

    private static String styleAttr(String attrs) {
        String s = attr(attrs, "style");
        if (s == null) return "";
        StringBuilder b = new StringBuilder();
        for (String decl : s.split(";")) {
            int c = decl.indexOf(':');
            if (c <= 0) continue;
            String prop = decl.substring(0, c).trim().toLowerCase(Locale.US);
            String val = decl.substring(c + 1).trim();
            if (!STYLE.contains(prop) || val.isEmpty() || val.length() > 120) continue;
            String low = val.toLowerCase(Locale.US);
            if (low.contains("url(") || low.contains("expression") || low.contains("@import")
                    || low.contains("javascript") || val.indexOf('\\') >= 0
                    || val.indexOf('<') >= 0 || val.indexOf('>') >= 0 || val.indexOf('"') >= 0) continue;
            if (b.length() > 0) b.append(';');
            b.append(prop).append(':').append(val);
        }
        return b.length() == 0 ? "" : " style=\"" + b + "\"";
    }

    /* ---------------- 小工具 ---------------- */

    private static String attr(String attrs, String key) {
        int i = 0;
        int n = attrs.length();
        while (i < n) {
            while (i < n && (isSpace(attrs.charAt(i)) || attrs.charAt(i) == '/')) i++;
            int s = i;
            while (i < n && attrs.charAt(i) != '=' && !isSpace(attrs.charAt(i))) i++;
            String name = attrs.substring(s, Math.min(i, n)).toLowerCase(Locale.US);
            while (i < n && isSpace(attrs.charAt(i))) i++;
            if (i < n && attrs.charAt(i) == '=') {
                i++;
                while (i < n && isSpace(attrs.charAt(i))) i++;
                String val;
                if (i < n && (attrs.charAt(i) == '"' || attrs.charAt(i) == '\'')) {
                    char q = attrs.charAt(i);
                    int e = attrs.indexOf(q, i + 1);
                    if (e < 0) e = n;
                    val = attrs.substring(i + 1, e);
                    i = e + 1;
                } else {
                    int e = i;
                    while (e < n && !isSpace(attrs.charAt(e))) e++;
                    val = attrs.substring(i, e);
                    i = e;
                }
                if (key.equals(name)) return unescape(val);
            }
        }
        return null;
    }

    private static boolean isSpace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\r';
    }

    private static String local(String n) {
        int c = n.indexOf(':');
        return c >= 0 ? n.substring(c + 1) : n;
    }

    private static String dirOf(String path) {
        int s = path.lastIndexOf('/');
        return s < 0 ? "" : path.substring(0, s);
    }

    private static String stripExt(String name) {
        int s = name.lastIndexOf('.');
        int d = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        return s > d ? name.substring(0, s) : name;
    }

    private static String clip(String t) {
        return t.length() > 40 ? t.substring(0, 40) + "…" : t;
    }

    private static int cp(String s) {
        return s.codePointCount(0, s.length());
    }

    private static String stripBom(String s) {
        return s.startsWith("\uFEFF") ? s.substring(1).trim() : s;
    }

    private static String collapse(String s) {
        StringBuilder b = new StringBuilder(s.length());
        boolean space = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\u00a0' || c == '\u3000') {
                space = true;
                continue;
            }
            if (space && b.length() > 0) b.append(' ');
            space = false;
            b.append(c);
        }
        return b.toString();
    }

    private static String esc(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '&') b.append("&amp;");
            else if (c == '<') b.append("&lt;");
            else if (c == '>') b.append("&gt;");
            else b.append(c);
        }
        return b.toString();
    }

    private static String escAttr(String s) {
        return esc(s).replace("\"", "&quot;");
    }

    private static String unescape(String s) {
        if (s.indexOf('&') < 0) return s;
        StringBuilder b = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c != '&') {
                b.append(c);
                i++;
                continue;
            }
            int semi = s.indexOf(';', i + 1);
            if (semi < 0 || semi - i > 10) {
                b.append(c);
                i++;
                continue;
            }
            String ent = s.substring(i + 1, semi);
            Integer code = entity(ent);
            if (code == null) {
                b.append(c);
                i++;
                continue;
            }
            b.appendCodePoint(code);
            i = semi + 1;
        }
        return b.toString();
    }

    private static Integer entity(String ent) {
        if ("amp".equals(ent)) return 38;
        if ("lt".equals(ent)) return 60;
        if ("gt".equals(ent)) return 62;
        if ("quot".equals(ent)) return 34;
        if ("apos".equals(ent)) return 39;
        if ("nbsp".equals(ent)) return 32;
        // 常见排版实体（用户要「保留排版」：字面量 &mdash; 是可见缺陷），码位全部为 BMP
        if ("mdash".equals(ent)) return 0x2014;
        if ("ndash".equals(ent)) return 0x2013;
        if ("hellip".equals(ent)) return 0x2026;
        if ("ldquo".equals(ent)) return 0x201C;
        if ("rdquo".equals(ent)) return 0x201D;
        if ("lsquo".equals(ent)) return 0x2018;
        if ("rsquo".equals(ent)) return 0x2019;
        if ("laquo".equals(ent)) return 0xAB;
        if ("raquo".equals(ent)) return 0xBB;
        if ("copy".equals(ent)) return 0xA9;
        if ("reg".equals(ent)) return 0xAE;
        if ("trade".equals(ent)) return 0x2122;
        if ("deg".equals(ent)) return 0xB0;
        if ("plusmn".equals(ent)) return 0xB1;
        if ("times".equals(ent)) return 0xD7;
        if ("divide".equals(ent)) return 0xF7;
        if ("middot".equals(ent)) return 0xB7;
        if ("bull".equals(ent)) return 0x2022;
        if ("dagger".equals(ent)) return 0x2020;
        if ("euro".equals(ent)) return 0x20AC;
        if ("pound".equals(ent)) return 0xA3;
        if ("yen".equals(ent)) return 0xA5;
        if ("cent".equals(ent)) return 0xA2;
        if ("sect".equals(ent)) return 0xA7;
        if ("para".equals(ent)) return 0xB6;
        try {
            if (ent.startsWith("#x") || ent.startsWith("#X")) return Integer.parseInt(ent.substring(2), 16);
            if (ent.startsWith("#")) return Integer.parseInt(ent.substring(1));
        } catch (Exception ignored) { }
        return null;
    }

    private static int[] bounds(File f) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            int w = Math.max(0, o.outWidth);
            int h = Math.max(0, o.outHeight);
            // EXIF 5–8：Chromium 会转正显示，占位宽高也得跟着交换，否则加载前横占位、加载后跳竖图（spec §3.7）
            return BookServer.orientation(f) >= 5 ? new int[]{h, w} : new int[]{w, h};
        } catch (Throwable t) {
            return new int[]{0, 0};
        }
    }

    private static boolean sniffZip(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            int a = in.read();
            int b = in.read();
            return a == 'P' && b == 'K';
        } catch (IOException e) {
            return false;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private static byte[] readAll(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.min(f.length(), 1 << 20));
            byte[] buf = new byte[65536];
            for (int n; (n = in.read(buf)) > 0; ) bo.write(buf, 0, n);
            return bo.toByteArray();
        } catch (IOException e) {
            return null;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry e) throws IOException, ImportException {
        InputStream in = zip.getInputStream(e);
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream((int) Math.max(64, Math.min(e.getSize(), 1 << 20)));
            byte[] buf = new byte[65536];
            long n = 0;
            for (int r; (r = in.read(buf)) > 0; ) {
                bo.write(buf, 0, r);
                n += r;
                account(n, r); // 实际字节：单条 32MB / 总量 400MB 硬截断
            }
            return bo.toByteArray();
        } finally {
            in.close();
        }
    }

    /** 读到实际字节 n（本条累计）、本次增量 delta：超单条 32MB 或整次导入 400MB → too_large */
    private static void account(long n, long delta) throws ImportException {
        if (n > MAX_ENTRY) throw new ImportException("too_large", MSG_EPUB_BIG);
        unzipTotal += delta;
        if (unzipTotal > MAX_UNZIP) throw new ImportException("too_large", MSG_EPUB_BIG);
    }

    /** ZIP 条目：先精确，再小写表回退 */
    private static ZipEntry entryOf(ZipFile zip, String path) {
        if (path == null) return null;
        ZipEntry e = zip.getEntry(path);
        if (e != null) return e;
        String low = path.toLowerCase(Locale.US);
        java.util.Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) {
            ZipEntry x = en.nextElement();
            if (x.getName().toLowerCase(Locale.US).equals(low)) return x;
        }
        return null;
    }

    private static void copyEntry(ZipFile zip, ZipEntry e, File dst) throws IOException, ImportException {
        File parent = dst.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) throw new IOException("mkdirs");
        InputStream in = zip.getInputStream(e);
        OutputStream out = new FileOutputStream(dst);
        try {
            byte[] buf = new byte[65536];
            long n = 0;
            for (int r; (r = in.read(buf)) > 0; ) {
                out.write(buf, 0, r);
                n += r;
                account(n, r); // 实际字节：单条 32MB / 总量 400MB 硬截断
            }
        } finally {
            try { in.close(); } catch (IOException ignored) { }
            out.close();
        }
    }

    private static void writeFile(File f, byte[] data) throws ImportException {
        OutputStream out = null;
        try {
            out = new FileOutputStream(f);
            out.write(data);
        } catch (IOException e) {
            throw new ImportException("nospace", MSG_NOSPACE);
        } finally {
            if (out != null) try { out.close(); } catch (IOException ignored) { }
        }
    }

    private static void rmrf(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) rmrf(k);
        }
        f.delete();
    }
}
