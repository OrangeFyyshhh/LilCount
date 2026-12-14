package com.orangefish.lilcount;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.webkit.WebResourceResponse;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.util.HashMap;

/**
 * https://appassets.local/book/&lt;id&gt;/&lt;name&gt; 的供应与按需缩放（spec B §3.7 / §3.8）。
 * 只放行 cover 与 res/ 开头；其余（book.json / .t/ / 越界）一律 404。
 */
public final class BookServer {

    private BookServer() {
    }

    static WebResourceResponse serve(Context c, Uri url) {
        if (url == null) return null;
        String path = url.getPath();
        if (path == null || !path.startsWith("/book/")) return null;
        String rest = path.substring(6);
        int slash = rest.indexOf('/');
        if (slash <= 0 || slash == rest.length() - 1) return notFound();
        String id = rest.substring(0, slash);
        String name = rest.substring(slash + 1);
        if (!id.matches(BookStore.ID_RE)) return notFound();
        File f = BookStore.resolve(new File(BookStore.dir(c), id), name);
        if (f == null) return notFound();
        String w = url.getQueryParameter("w");
        if (w != null) {
            int edge = 1280;
            try {
                edge = Math.max(64, Math.min(1280, Integer.parseInt(w.trim())));
            } catch (Exception ignored) { }
            f = scaled(f, edge);
        }
        try {
            return new WebResourceResponse(BookStore.mimeOf(f), null, new FileInputStream(f));
        } catch (IOException e) {
            return notFound();
        }
    }

    /**
     * 命中/生成 books/&lt;id&gt;/.t/&lt;md5(name)&gt;-&lt;edge&gt;-o&lt;orientation&gt;-v2；失败或 OOM 回退原文件。
     * 缓存键带 orientation：旧的横躺产物不再命中（spec §3.7）。
     * 末尾的 -v2 是「生成算法代数」：采样循环改成「只降不补」后像素变了，老产物（750×500）必须作废。
     */
    private static File scaled(File src, int maxEdge) {
        try {
            File root = src.getParentFile();
            while (root != null && !(new File(root, "book.json")).isFile()) root = root.getParentFile();
            if (root == null) return src;
            String rel = src.getAbsolutePath().substring(root.getAbsolutePath().length() + 1);
            int ori = orientation(src);
            File cache = new File(new File(root, ".t"), md5(rel) + "-" + maxEdge + "-o" + ori + "-v2");
            if (cache.isFile() && cache.length() > 0) return cache;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getPath(), o);
            int longest = Math.max(o.outWidth, o.outHeight);
            if (longest <= 0) return src;
            if (longest <= maxEdge && src.length() <= 512 * 1024) return src;
            // 取「最大的 2 的幂，使采样后仍 ≥ maxEdge」：剩下的差额交给 createScaledBitmap 精确缩。
            // 反写成「最小的 2 的幂使采样后 ≤ maxEdge」会缩过头（3000 边 → sample 4 → 750×500，永远不再进缩放分支）。
            int sample = 1;
            while (longest / (sample * 2) >= maxEdge) sample *= 2;
            BitmapFactory.Options big = new BitmapFactory.Options();
            big.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(src.getPath(), big);
            if (bm == null) return src;
            if (ori > 1) {
                // 再编码不写回 EXIF：先按 orientation 转正/镜像，后面采样与压缩都在这张已转正的图上
                Bitmap up = Bitmap.createBitmap(bm, 0, 0, bm.getWidth(), bm.getHeight(), upright(ori), true);
                if (up == null) return src;
                if (up != bm) bm.recycle();
                bm = up;
            }
            if (Math.max(bm.getWidth(), bm.getHeight()) > maxEdge) {
                float scale = (float) maxEdge / Math.max(bm.getWidth(), bm.getHeight());
                Bitmap small = Bitmap.createScaledBitmap(bm,
                        Math.max(1, Math.round(bm.getWidth() * scale)),
                        Math.max(1, Math.round(bm.getHeight() * scale)), true);
                if (small != bm) bm.recycle();
                bm = small;
            }
            File parent = cache.getParentFile();
            if (parent != null && !parent.isDirectory()) parent.mkdirs();
            File tmp = new File(cache.getPath() + ".tmp");
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                bm.compress(bm.hasAlpha() ? Bitmap.CompressFormat.PNG : Bitmap.CompressFormat.JPEG, 82, out);
            } finally {
                out.close();
                bm.recycle();
            }
            if (!tmp.renameTo(cache)) {
                tmp.delete();
                return src;
            }
            return cache;
        } catch (OutOfMemoryError e) {
            return src;
        } catch (Throwable t) {
            return src;
        }
    }

    /** EXIF orientation 对应的转正矩阵（1 原样，2/4 镜像，3 转 180°，5–8 含 ±90° 与镜像） */
    private static Matrix upright(int ori) {
        Matrix m = new Matrix();
        switch (ori) {
            case 2: m.setScale(-1, 1); break;
            case 3: m.setRotate(180); break;
            case 4: m.setScale(1, -1); break;
            case 5: m.setRotate(90); m.postScale(-1, 1); break;
            case 6: m.setRotate(90); break;
            case 7: m.setRotate(-90); m.postScale(-1, 1); break;
            case 8: m.setRotate(-90); break;
            default: break;
        }
        return m;
    }

    /**
     * 只读文件头拿 EXIF orientation（1–8，读不到按 1）：JPEG 的 APP1 → TIFF 头 → IFD0 的 0x0112。
     * 不用 ExifInterface：避免整图解码路径依赖，也让 JVM 侧能用真字节验证。
     */
    static int orientation(File f) {
        InputStream in = null;
        try {
            in = new FileInputStream(f);
            byte[] b = new byte[1 << 16];
            int n = 0;
            for (int r; n < b.length && (r = in.read(b, n, b.length - n)) > 0; ) n += r;
            if (n < 4 || (b[0] & 0xff) != 0xFF || (b[1] & 0xff) != 0xD8) return 1;
            int i = 2;
            while (i + 4 <= n) {
                if ((b[i] & 0xff) != 0xFF) {
                    i++;
                    continue;
                }
                while (i + 1 < n && (b[i + 1] & 0xff) == 0xFF) i++;
                if (i + 4 > n) break;
                int marker = b[i + 1] & 0xff;
                if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                    i += 2;
                    continue;
                }
                if (marker == 0xD9 || marker == 0xDA) break;
                int len = ((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff);
                if (len < 2 || i + 2 + len > n) break;
                if (marker == 0xE1 && len >= 8 && b[i + 4] == 'E' && b[i + 5] == 'x' && b[i + 6] == 'i'
                        && b[i + 7] == 'f' && b[i + 8] == 0 && b[i + 9] == 0) {
                    return tiff(b, i + 10, i + 2 + len);
                }
                i += 2 + len;
            }
            return 1;
        } catch (Throwable t) {
            return 1;
        } finally {
            if (in != null) try { in.close(); } catch (IOException ignored) { }
        }
    }

    /** TIFF 头 + IFD0 里找 0x0112；[t, end) 是 APP1 内的 TIFF 数据范围 */
    private static int tiff(byte[] b, int t, int end) {
        if (t + 8 > end) return 1;
        boolean le = b[t] == 'I' && b[t + 1] == 'I';
        if (!le && !(b[t] == 'M' && b[t + 1] == 'M')) return 1;
        if (u16(b, t + 2, le) != 42) return 1;
        int ifd = t + u32(b, t + 4, le);
        if (ifd < t || ifd + 2 > end) return 1;
        int count = u16(b, ifd, le);
        for (int k = 0; k < count; k++) {
            int e = ifd + 2 + k * 12;
            if (e + 12 > end) break;
            if (u16(b, e, le) == 0x0112) {
                if (u16(b, e + 2, le) != 3) return 1; // 只认 SHORT；type 换成 LONG/BYTE 时按 SHORT 读会得 0（大端）
                int v = u16(b, e + 8, le);
                return v >= 1 && v <= 8 ? v : 1;
            }
        }
        return 1;
    }

    private static int u16(byte[] b, int i, boolean le) {
        return le ? ((b[i] & 0xff) | ((b[i + 1] & 0xff) << 8))
                : (((b[i] & 0xff) << 8) | (b[i + 1] & 0xff));
    }

    private static int u32(byte[] b, int i, boolean le) {
        return le ? ((b[i] & 0xff) | ((b[i + 1] & 0xff) << 8) | ((b[i + 2] & 0xff) << 16) | ((b[i + 3] & 0xff) << 24))
                : (((b[i] & 0xff) << 24) | ((b[i + 1] & 0xff) << 16) | ((b[i + 2] & 0xff) << 8) | (b[i + 3] & 0xff));
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found",
                new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String md5(String s) {
        try {
            byte[] h = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < h.length; i++) {
                b.append(Character.forDigit((h[i] >> 4) & 0xf, 16));
                b.append(Character.forDigit(h[i] & 0xf, 16));
            }
            return b.toString();
        } catch (Exception e) {
            return String.valueOf(s.hashCode());
        }
    }
}
