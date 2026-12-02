package com.orangefish.lilcount;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.webkit.WebView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/**
 * 应用内更新的原生实现（spec §8.2）：
 * 拉 update.json、流式下载 + SHA-256、清理临时文件、拉起系统安装器。
 * 网页只发指令与画进度，下载与校验都在这里完成，不占 WebView 线程。
 */
public class UpdateManager {

    private static final String TAG = "LilCount";
    private static final String DIR = "update";
    private static final String PREFS = "update";
    /** 待安装记录唯一键（S4 三次修复）：写入 / 恢复 / cancel / clearInstalled / fail 全用这一个 */
    private static final String PENDING_V2 = "pending_v2";
    /** 历史遗留键（更早版本只存文件名）：只读 / 清理，绝不写入 */
    private static final String LEGACY_PENDING = "pending";
    /** 进度回调上限：最多 200ms 一次（spec §3.4） */
    private static final long CALLBACK_GAP = 200;

    private final Activity activity;
    private volatile WebView web;

    private volatile String state = "idle";   // idle | downloading | verifying | ready | failed
    private volatile long done = 0;
    private volatile long total = 0;
    private volatile String err = "";
    private volatile boolean cancelled = false;
    /** 下载令牌计数器（nit）：每次 startDownload 自增，线程只认自己领取的那一份 */
    private volatile long downloadId = 0;
    private volatile File target;
    private volatile Thread worker;
    private long lastCallback;
    /** 待安装包自身版本（spec §3.4.1）：来自持久化记录 / 本次下载参数，绝不从文件名反推 */
    private volatile long pendCode = 0;
    private volatile String pendName = "";
    /** 本次下载的包版本（startDownload 入参，落成 ready 时转正为 pend*） */
    private volatile long dlCode = 0;
    private volatile String dlName = "";

    /** install() 的 startActivityForResult 请求码 */
    static final int REQ_INSTALL = 4201;

    public UpdateManager(Activity activity, WebView web) {
        this.activity = activity;
        this.web = web;
        restorePending();
        syncInstalled();   /* 冷启动即兑底：上次装的包在进程死掉前就装完的情况 */
    }

    /* ---------------- update.json ---------------- */

    /** 独立实现，不复用 Bridge.httpGet（那个写死了东财 Referer） */
    static String fetchJson(String url) {
        if (url == null || (!url.startsWith("https://") && !url.startsWith("http://"))) {
            return "__ERR__badurl";
        }
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(6000);
            c.setReadTimeout(10000);
            c.setRequestProperty("User-Agent", "LilCount-Update");
            c.setRequestProperty("Cache-Control", "no-cache");
            int code = c.getResponseCode();
            if (code >= 400) return "__ERR__http" + code;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                // update.json 只有几百字节，跑飞就停
                if (bo.size() > 64 * 1024) break;
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable t) {
            return "__ERR__" + t.getMessage();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /* ---------------- 下载 ---------------- */

    String startDownload(String json) {
        String url;
        String sha;
        String name;
        long size;
        try {
            org.json.JSONObject o = new org.json.JSONObject(json);
            url = o.optString("url", "");
            sha = o.optString("sha256", "").toLowerCase();
            name = o.optString("name", "");
            size = o.optLong("size", 0);
            dlCode = o.optLong("versionCode", 0);
            dlName = o.optString("versionName", "");
        } catch (Throwable t) {
            return "__ERR__badjson";
        }
        if (!url.startsWith("https://") && !url.startsWith("http://")) return "__ERR__badurl";
        /* sha256 缺失或非法一律拒绝，不进入下载、更不会进 ready（spec §3.5 / 评审第 2 条）；
           versionCode 缺失也拒绝：兜底清理靠它与已装版本比对，落 0 会永远无法清（spec §3.4.1） */
        if (!isHex64(sha)) return "__ERR__nohash";
        if (dlCode <= 0) return "__ERR__nover";

        /* 独立取消令牌（nit）：先领取本次下载的令牌，再 cancel() 旧下载。
           旧线程醒来后令牌已不匹配，即便 joinQuietly 2s 超时它也没机会
           把旧包写成 ready、覆盖新记录（评审 r2 第 4 条） */
        final long myToken = ++downloadId;
        Thread old = worker;
        cancel();                      // 同时只允许一个下载
        joinQuietly(old);              // 等旧线程退出，避免它还没停就清到新目标文件（评审第 7 条）
        File dir = dir();
        if (!dir.exists() && !dir.mkdirs()) return "__ERR__nodir";
        cleanup(null);                 // 上一次残留的半截文件
        File apk = new File(dir, "LilCount-" + safeName(name) + ".apk");

        if (size > 0 && dir.getUsableSpace() < size + 2L * 1024 * 1024) {
            state = "failed";
            err = "nospace";
            done = 0;
            notifyJs(true);
            return "__ERR__nospace";
        }

        /* 独立取消令牌（nit）：线程只认自己领取的那一份令牌，
           新下载令牌自增后旧线程的令牌不再匹配，不会把旧包写成 ready */
        cancelled = false;             // 只为新下载清零，旧线程已由令牌隔离
        target = apk;
        done = 0;
        total = size;
        err = "";
        state = "downloading";
        final String fUrl = url, fSha = sha;
        final File fApk = apk;
        Thread t = new Thread(new Runnable() {
            public void run() {
                download(fUrl, fSha, fApk, myToken);
            }
        }, "lilcount-update");
        t.setDaemon(true);
        worker = t;
        t.start();
        notifyJs(true);
        return "ok";
    }

    private void download(String url, String sha, File apk, long myToken) {
        HttpURLConnection c = null;
        FileOutputStream out = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", "LilCount-Update");
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code >= 400) {
                fail("network");
                return;
            }
            long len = c.getContentLength();
            if (len > 0) {
                total = len;
                notifyJs(true);
            }
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            out = new FileOutputStream(apk);
            InputStream in = c.getInputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) {
                /* 令牌不匹配 = 已被更新的下载接管，立刻停手（不共享可重置布尔） */
                if (myToken != downloadId) return;
                if (cancelled) break;
                out.write(buf, 0, n);
                md.update(buf, 0, n);
                done += n;
                notifyJs(false);
            }
            out.flush();
            out.close();
            out = null;
            in.close();
            /* 落盘 / 落状态前再验一次令牌，且只有仍是当前下载才允许写记录 */
            if (myToken != downloadId) {
                delete(apk);
                return;
            }
            if (cancelled) {
                delete(apk);
                return;
            }
            if (done <= 0) {
                fail("network");
                return;
            }
            state = "verifying";
            notifyJs(true);
            if (sha.length() > 0 && !hex(md.digest()).equals(sha)) {
                delete(apk);
                fail("sha");
                return;
            }
            if (myToken != downloadId) {
                delete(apk);
                return;
            }
            total = done;
            state = "ready";
            pendCode = dlCode;
            pendName = dlName;
            prefs().edit().putString(PENDING_V2,
                    pendingJson(apk, dlCode, dlName, sha, done)).apply();
            notifyJs(true);
        } catch (Throwable t) {
            boolean noSpace = String.valueOf(t.getMessage()).toUpperCase().contains("ENOSPC")
                    || String.valueOf(t.getMessage()).toLowerCase().contains("no space");
            delete(apk);
            /* 令牌不匹配：这次下载早已作废，静默退出，不覆盖新下载的状态 */
            if (myToken != downloadId) return;
            if (cancelled) {
                state = "idle";
                return;
            }
            fail(noSpace ? "nospace" : "network");
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (Throwable ignored) {
                }
            }
            if (c != null) c.disconnect();
        }
    }

    String downloadState() {
        return "{\"state\":\"" + state + "\",\"done\":" + done +
                ",\"total\":" + total + ",\"err\":\"" + jsonEscape(err) + "\"" +
                ",\"versionCode\":" + pendCode +
                ",\"versionName\":\"" + jsonEscape(pendName) + "\"}";
    }

    /** 「取消下载」：删临时文件，回到可下载状态（spec §3.4） */
    String cancel() {
        cancelled = true;
        Thread t = worker;
        worker = null;
        if (t != null) t.interrupt();
        File f = target;
        target = null;
        if (f != null) delete(f);
        prefs().edit().remove(PENDING_V2).apply();
        pendCode = 0;
        pendName = "";
        state = "idle";
        done = 0;
        total = 0;
        err = "";
        return "ok";
    }

    /* ---------------- 安装 ---------------- */

    /** ok / need_permission / __ERR__<原因> */
    String install() {
        File f = target;
        if (f == null || !f.exists()) return "__ERR__nofile";
        try {
            /* 权限检查必须在 try 内（spec-addendum §3）：Android 8+ 未声明 REQUEST_INSTALL_PACKAGES 时
               canRequestPackageInstalls() 会抛 SecurityException，不能让它穿透到 WebView。
               抛错与「未授权」同样走 need_permission，界面显示「需要允许安装应用 / 去开启」*/
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                return "need_permission";
            }
            Uri uri = UpdateProvider.uriFor(f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            /* startActivityForResult 才拿得到安装器回执：RESULT_OK 才清记录删包，
               用户取消（RESULT_CANCELED）保留记录，下次仍可安装（spec §3.4.1 / §7.22） */
            activity.startActivityForResult(i, REQ_INSTALL);
            return "ok";
        } catch (SecurityException se) {
            /* 权限缺失 / ROM 限制：引导用户去开权限，而不是让界面只看到一条 __ERR__ */
            Log.e(TAG, "install (permission)", se);
            return "need_permission";
        } catch (Throwable t) {
            Log.e(TAG, "install", t);
            return "__ERR__" + t.getMessage();
        }
    }

    /** 安装器回执（MainActivity.onActivityResult 转发）：完成才清，取消保留。
        注意很多 ROM 对 ACTION_VIEW 安装器不回 RESULT_OK（回 CANCELED 或根本不回调），
        真正的兜底在 onResume → syncInstalled()（spec §3.4.1 / S4 二次修复）。 */
    void onInstallResult(int resultCode) {
        if (resultCode == Activity.RESULT_OK) clearInstalled();
    }

    /** 兜底：不依赖安装器回执。回到前台时比对已装 versionCode 与待装记录，
        已装 >= 待装即视为装完，清记录删包；否则（真取消）保留（spec §7.22）。 */
    void syncInstalled() {
        if (pendCode <= 0 || !"ready".equals(state)) return;
        long installed = installedVersionCode();
        if (installed >= pendCode) clearInstalled();
    }

    /** 当前已安装的 versionCode；异常按 0 处理（不误清） */
    private long installedVersionCode() {
        try {
            PackageInfo pi = activity.getPackageManager().getPackageInfo(activity.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return pi.getLongVersionCode();
            return pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 安装完成：清待安装记录、删 APK，回到 idle（spec §7.22） */
    private void clearInstalled() {
        File f = target;
        target = null;
        if (f != null) delete(f);
        prefs().edit().remove(PENDING_V2).apply();
        pendCode = 0;
        pendName = "";
        state = "idle";
        done = 0;
        total = 0;
        err = "";
        notifyJs(true);
    }

    /** 打开「安装未知应用」的系统设置页 */
    String openPermission() {
        if (Build.VERSION.SDK_INT < 26) return "ok";
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
            i.setData(Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(i);
            return "ok";
        } catch (Throwable t) {
            Log.e(TAG, "openPermission", t);
            return "__ERR__" + t.getMessage();
        }
    }

    /* ---------------- 生命周期 ---------------- */

    /** 网页销毁后不再回调（下载线程自己会跑完） */
    void detach() {
        web = null;
    }

    /* ---------------- 内部 ---------------- */

    private void restorePending() {
        String rec = prefs().getString(PENDING_V2, "");
        File keep = null;
        /* 记录存在与否决定 cleanup 行为（S4 三次修复 blocker）：
           有记录但坏掉 → 只清键，绝不清目录、绝不把记录当文件名删；
           没有记录 → 才允许 cleanup(null) 清空残留 */
        boolean haveRecord = rec.length() > 0;
        if (haveRecord) {
            boolean parsed = false;
            try {
                org.json.JSONObject o = new org.json.JSONObject(rec);
                String fn = o.optString("file", "");
                long code = o.optLong("versionCode", 0);
                String vname = o.optString("versionName", "");
                if (fn.length() > 0) {
                    File f = new File(dir(), fn);
                    if (f.exists() && f.length() > 0) {
                        /* 版本号只能来自这条记录；记录坏了就按无包处理，绝不从文件名反推 */
                        if (code > 0 && vname.length() > 0) {
                            keep = f;
                            target = f;
                            done = total = f.length();
                            pendCode = code;
                            pendName = vname;
                            state = "ready";
                            parsed = true;
                        }
                    }
                }
            } catch (Throwable t) {
                parsed = false;
            }
            if (!parsed) {
                prefs().edit().remove(PENDING_V2).apply();
            }
        } else {
            /* 真旧版记录：值就是文件名。像 JSON（以 { 开头，历史上误写入的 JSON 串）
               的值绝不拿来删任何东西，只清键；不像 JSON 才按文件名删那个旧包。
               （ LEGACY_PENDING 只读 / 只清，绝不写入；写入走 PENDING_V2） */
            String legacy = prefs().getString(LEGACY_PENDING, "");
            if (legacy.length() > 0 && !legacy.startsWith("{")) {
                File legacyApk = new File(dir(), legacy);
                if (legacyApk.isFile()) delete(legacyApk);
            }
            prefs().edit().remove(LEGACY_PENDING).apply();
        }
        /* 没有记录 → cleanup(null) 清空残留；记录有效 → 只清杂文件保住目标；
           有记录但坏掉 → 绝不 cleanup，保留目录里的包（S4 三次修复 blocker） */
        if (!haveRecord || keep != null) cleanup(keep);
    }

    /** 清理 filesDir/update 下的临时文件，keep 是当前仍待安装的那一个 */
    private void cleanup(File keep) {
        File[] files = dir().listFiles();
        if (files == null) return;
        for (File f : files) {
            if (keep != null && keep.getAbsolutePath().equals(f.getAbsolutePath())) continue;
            delete(f);
        }
    }

    private void fail(String why) {
        state = "failed";
        err = why;
        done = 0;
        prefs().edit().remove(PENDING_V2).apply();
        notifyJs(true);
    }

    private void notifyJs(boolean force) {
        long now = System.currentTimeMillis();
        if (!force && now - lastCallback < CALLBACK_GAP) return;
        lastCallback = now;
        final WebView w = web;
        if (w == null) return;
        final String js = "window.__updateProgress && window.__updateProgress(" + downloadState() + ")";
        activity.runOnUiThread(new Runnable() {
            public void run() {
                try {
                    w.evaluateJavascript(js, null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private File dir() {
        return new File(activity.getFilesDir(), DIR);
    }

    private SharedPreferences prefs() {
        return activity.getSharedPreferences(PREFS, Activity.MODE_PRIVATE);
    }

    private static void delete(File f) {
        try {
            if (f != null && f.exists()) f.delete();
        } catch (Throwable ignored) {
        }
    }

    /** 旧下载线程退出后再动目录（评审第 7 条的窄窗口） */
    private static void joinQuietly(Thread t) {
        if (t == null) return;
        try {
            t.join(2000);
        } catch (Throwable ignored) {
        }
    }

    /** 64 位十六进制（spec §3.5）；空串也算非法 */
    private static boolean isHex64(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) return false;
        }
        return true;
    }

    /** 待安装记录（spec §3.4.1）：六项一起落盘 */
    private static String pendingJson(File apk, long code, String vname, String sha, long size) {
        return "{\"file\":\"" + jsonEscape(apk.getName()) +
                "\",\"versionCode\":" + code +
                ",\"versionName\":\"" + jsonEscape(vname == null ? "" : vname) +
                "\",\"sha256\":\"" + jsonEscape(sha == null ? "" : sha) +
                "\",\"size\":" + size +
                ",\"at\":" + System.currentTimeMillis() + "}";
    }

    private static String safeName(String name) {
        String s = name == null ? "" : name.replaceAll("[^0-9A-Za-z._-]", "");
        if (s.length() == 0) s = "new";
        if (s.length() > 40) s = s.substring(0, 40);
        return s;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            int v = b & 0xff;
            if (v < 16) sb.append('0');
            sb.append(Integer.toHexString(v));
        }
        return sb.toString();
    }

    private static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') sb.append('\\').append(ch);
            else if (ch < 0x20) sb.append(' ');
            else sb.append(ch);
        }
        return sb.toString();
    }
}
