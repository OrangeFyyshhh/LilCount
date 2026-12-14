package com.orangefish.lilcount;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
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

    /** 命中/生成 books/&lt;id&gt;/.t/&lt;md5(name)&gt;-&lt;edge&gt;；失败或 OOM 回退原文件 */
    private static File scaled(File src, int maxEdge) {
        try {
            File root = src.getParentFile();
            while (root != null && !(new File(root, "book.json")).isFile()) root = root.getParentFile();
            if (root == null) return src;
            String rel = src.getAbsolutePath().substring(root.getAbsolutePath().length() + 1);
            File cache = new File(new File(root, ".t"), md5(rel) + "-" + maxEdge);
            if (cache.isFile() && cache.length() > 0) return cache;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(src.getPath(), o);
            int longest = Math.max(o.outWidth, o.outHeight);
            if (longest <= 0) return src;
            if (longest <= maxEdge && src.length() <= 512 * 1024) return src;
            int sample = 1;
            while (longest / sample > maxEdge) sample *= 2;
            BitmapFactory.Options big = new BitmapFactory.Options();
            big.inSampleSize = sample;
            Bitmap bm = BitmapFactory.decodeFile(src.getPath(), big);
            if (bm == null) return src;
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
