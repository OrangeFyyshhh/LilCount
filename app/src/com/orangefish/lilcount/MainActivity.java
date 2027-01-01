package com.orangefish.lilcount;

import android.annotation.SuppressLint;
import android.app.AlertDialog;
import android.app.Activity;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.FrameLayout;
import android.util.Base64;
import android.util.Log;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import com.orangefish.lilcount.agent.AgentSink;
import com.orangefish.lilcount.agent.AgentWiring;
import com.orangefish.lilcount.ui.AgentScreen;
import com.orangefish.lilcount.ui.BackDispatcher;
import com.orangefish.lilcount.ui.ConfirmCardData;
import com.orangefish.lilcount.ui.ConfirmCenter;
import com.orangefish.lilcount.ui.LedgerScreen;
import com.orangefish.lilcount.ui.MenuPopover;
import com.orangefish.lilcount.ui.NavState;
import com.orangefish.lilcount.ui.ReaderProgress;
import com.orangefish.lilcount.ui.ReaderScreen;
import com.orangefish.lilcount.ui.SchemeKt;
import com.orangefish.lilcount.ui.ShareCardScreen;
import com.orangefish.lilcount.ui.Sidebar;
import com.orangefish.lilcount.ui.TabBar;
import com.orangefish.lilcount.ui.TabBarOverlay;
import com.orangefish.lilcount.ui.TabId;
import com.orangefish.lilcount.ui.TabState;
import com.orangefish.lilcount.ui.ThemeOverlay;
import com.orangefish.lilcount.ui.Toast;
import com.orangefish.lilcount.ui.UiFlags;
import com.orangefish.lilcount.ui.pages.SidebarDeps;
import com.orangefish.lilcount.ui.pages.SidebarPageId;
import kotlin.Unit;
import kotlin.jvm.functions.Function1;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * 壳：assets 里的网页通过 https://appassets.local 提供，
 * localStorage 才有正常来源；同时暴露 Native 桥（存图、桌面小组件）。
 */
public class MainActivity extends Activity {

    private static final String ORIGIN = "https://appassets.local/";
    private WebView web;
    /* S3 W1：flag.ledger 打开时挂原生账本页；关闭时保持 0.40 的 WebView 账本 */
    private LedgerScreen ledgerScreen;
    /* S3 W2：flag.agent 打开时挂原生对话页；关闭时保持 S2 的 WebView 对话 */
    private AgentScreen agentScreen;
    /* S3 W3：flag.sidebar 打开时挂左抽屉 + 9 个入口页；关闭时保持五 tab 旧导航 */
    private Sidebar sidebar;
    /* S3 W5：底部三 tab（账本 / 智能体 / 菜单），只在两个原生页都挂上时接管显隐 */
    private TabBar tabBar;
    private NavState navState;
    private MenuPopover menuPopover;
    /* S3 W4：阅读器 + 分享卡全屏页（flag.reader / flag.share 各自开关，关掉保持旧 WebView / canvas 页） */
    private ReaderScreen readerScreen;
    private ShareCardScreen shareScreen;
    /* S3 修复 M6：确认卡唯一全局承载，挂在根层最后（高于 reader / share / sidebar）。 */
    private ConfirmCenter confirmCenter;
    private BackDispatcher.Registration regConfirm;
    private int lastNightMask;
    private static String reloadTab;
    private static ArrayList<String> reloadStack;
    /* C2 方案一：主题 recreate 期间把运行时（DataStore / AgentWiring / CardRegistry）与应用级 sink 保留，
       旧 Activity 销毁时不关库；新 Activity 的 sink 经 active 路由到当前实例。 */
    private static volatile MainActivity active;
    private static AgentWiring retainedAgent;
    private static DataStore retainedDataStore;
    private boolean keepRuntimeOnDestroy;
    private boolean nativeOverlayOpen = false;
    private boolean overlayOpen = false;
    private boolean sheetOpen = false;
    private int tabBarHeight = -1;
    private Function1<? super String, Unit> pendingDataCallback;
    static final String UPDATE_JSON_URL = "https://gitee.com/checkGitee/lil-count/raw/master/update.json";
    private int coldStartGen;
    private boolean coldStartRestore;
    private FrameLayout rootView;
    private boolean pendingLedger = false;
    private UpdateManager updater;
    private DataStore dataStore;
    private AgentWiring agent;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    /* W6：导入线程只做 IO / 解析，收尾的 UI 刷新一律经这里回主线程（非主线程改 View 会崩） */
    private final ImportUi importUi = new ImportUi(mainHandler);
    static final int REQ_PICK_BOOK = 4301;
    static final int REQ_PICK_DATA = 4302;
    private volatile boolean importing;
    private long lastProgressAt; private String lastPhase;
    private final BookParser.Progress progress = new BookParser.Progress() {
        public void onProgress(String phase, int pct) { postProgress(phase, pct); }
    };

    @Override
    protected void attachBaseContext(Context newBase) {
        String raw;
        try {
            raw = newBase.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).getString("scheme", SchemeKt.DEFAULT_THEME);
        } catch (Throwable t) {
            raw = SchemeKt.DEFAULT_THEME;
        }
        final String theme = SchemeKt.normalizeTheme(raw);
        if (!theme.equals(raw)) {
            try {
                newBase.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE).edit().putString("scheme", theme).apply();
            } catch (Throwable ignored) {
            }
        }
        Configuration cfg = new Configuration(newBase.getResources().getConfiguration());
        cfg.uiMode = SchemeKt.themeNightMode(theme, cfg.uiMode);
        super.attachBaseContext(newBase.createConfigurationContext(cfg));
    }

    /** m12：外观切换后按已存 scheme 重建（<31 或配置未变化时由 AppearancePage 调用）。 */
    public static void recreateForScheme() {
        MainActivity m = active;
        if (m == null) return;
        if (m.agentScreen != null) m.agentScreen.retainForRecreate();
        m.keepRuntimeOnDestroy = true;
        m.recreate();
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        active = this;
        lastNightMask = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        applySystemBars();
        handleIntent(getIntent());
        try {
            boot();
            String savedTab = state != null ? state.getString("s3.tab") : reloadTab;
            ArrayList<String> savedStack = state != null
                    ? state.getStringArrayList("s3.sidebar") : reloadStack;
            coldStartRestore = (state != null || reloadTab != null || reloadStack != null || savedStack != null);
            reloadTab = null;
            reloadStack = null;
            restoreUiState(savedTab, savedStack);
        } catch (Throwable t) {
            Log.e("LilCount", "boot failed", t);
            CrashActivity.show(this, t);
        }
    }

    /** M5：状态栏 / 导航栏跟随主题 token；paper（values-night）置 light flags，ink 清 light flags。 */
    private void applySystemBars() {
        int bg = getColor(R.color.t_bg);
        Window w = getWindow();
        w.setStatusBarColor(bg);
        w.setNavigationBarColor(bg);
        View decor = w.getDecorView();
        boolean paper = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        int flags = decor.getSystemUiVisibility();
        int lightFlags = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
        if (Build.VERSION.SDK_INT >= 26) lightFlags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        flags = paper ? (flags | lightFlags) : (flags & ~lightFlags);
        decor.setSystemUiVisibility(flags);
    }

    /** M5：uiMode 变化重建并按 reloadTab / reloadStack 恢复 tab 与页面栈。 */
    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        int mask = newConfig.uiMode & Configuration.UI_MODE_NIGHT_MASK;
        if (mask != lastNightMask) {
            lastNightMask = mask;
            reloadTab = navState != null ? navState.getPageTab().name() : null;
            reloadStack = sidebar != null ? new ArrayList<>(sidebar.currentStack()) : null;
            if (agentScreen != null) agentScreen.retainForRecreate();
            keepRuntimeOnDestroy = true;
            applySystemBars();
            recreate();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        if (navState != null) outState.putString("s3.tab", navState.getPageTab().name());
        if (sidebar != null) outState.putStringArrayList("s3.sidebar", new ArrayList<>(sidebar.currentStack()));
    }

    private void restoreUiState(String tab, ArrayList<String> stack) {
        if (tabBar != null && navState != null && TabId.AGENT.name().equals(tab)) {
            navState.onTab(TabId.AGENT);
            tabBar.selectSilently(TabId.AGENT);
            showTab(TabId.AGENT);
        }
        if (sidebar != null && stack != null && !stack.isEmpty()) {
            List<String> keys = new ArrayList<>(stack);
            sidebar.restoreStack(keys);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        /* 兑底：ACTION_VIEW 安装器在很多 ROM 上不回 RESULT_OK，甚至不回调；
           回到前台时用已装 versionCode 对比待装记录，装完就地清（不阻塞、无网络） */
        if (updater != null) updater.syncInstalled();
        if (sidebar != null) sidebar.onTopPageResume();
        if (ledgerScreen != null) ledgerScreen.onResumeRefresh();
        if (web != null) {
            web.postDelayed(new Runnable() {
                public void run() {
                    web.evaluateJavascript("window.__resume && window.__resume()", null);
                }
            }, 120);
        }
        if (agentScreen != null && agentScreen.isShowing()) agentScreen.refreshStatus();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (sidebar != null) sidebar.onPermissionResult(requestCode, grantResults);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        /* 安装器回执：装完清待安装记录，用户取消则保留（spec §3.4.1） */
        if (requestCode == UpdateManager.REQ_INSTALL && updater != null) {
            updater.onInstallResult(resultCode);
        }
        if (requestCode == REQ_PICK_BOOK) {
            if (data != null && data.getData() != null) startImport(data.getData());
            else postImport("{\"ok\":false,\"error\":\"cancelled\"}");
            return;
        }
        if (requestCode == REQ_PICK_DATA) {
            String raw = (data != null && data.getData() != null) ? readUriText(data.getData()) : "";
            Function1<? super String, Unit> cb = pendingDataCallback;
            pendingDataCallback = null;
            if (cb != null) cb.invoke(raw);
        }
    }

    /** 设置页的导入：选文件 → 原文回给页面（页面自己解析 / 确认，不在这里写库）。 */
    private String readUriText(Uri uri) {
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return "";
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return bo.toString("UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private void startImport(final Uri uri) {
        new Thread(new Runnable() {
            public void run() { postImport(BookStore.importFrom(MainActivity.this, uri, progress)); }
        }, "lilcount-book-import").start();
    }

    private void postImport(final String json) {
        importing = false;
        /* spec-s2 §7.1：导入完成后静默入队建索引（单线程串行，不阻塞阅读与对话）；先 enqueue 再主线程刷新 */
        if (agent != null) {
            try {
                org.json.JSONObject o = new org.json.JSONObject(json);
                if (o.optBoolean("ok")) {
                    String id = o.optJSONObject("doc") == null ? "" : o.optJSONObject("doc").optString("id", "");
                    if (!id.isEmpty()) agent.enqueueBook(id);
                }
            } catch (Throwable ignored) {
            }
        }
        importUi.afterImport(new Runnable() {
            public void run() {
                postJs("__bookImported", json);
                if (sidebar != null) sidebar.onContentChanged();
                if (agentScreen != null) agentScreen.refreshStatus();
            }
        });
    }

    private void postProgress(final String phase, final int pct) {
        long now = android.os.SystemClock.uptimeMillis();
        if (pct < 100 && phase.equals(lastPhase) && now - lastProgressAt < 200) return; // 阶段切换不被 200ms 节流吞掉
        lastProgressAt = now; lastPhase = phase;
        postJs("__bookProgress", "{\"phase\":\"" + phase + "\",\"pct\":" + pct + "}");
    }

    private void postJs(final String fn, final String json) {
        mainHandler.post(new Runnable() {
            public void run() {
                WebView w = web;
                if (w != null) w.evaluateJavascript("window." + fn + " && window." + fn + "("
                        + org.json.JSONObject.quote(json) + ")", null);
            }
        });
    }

    /** C2：DataStore 回调不持有 Activity，重连到当前实例。 */
    private static void dispatchDataReady(String json) {
        MainActivity m = active;
        if (m != null) m.onDataReady(json);
    }

    private void onDataReady(String json) {
        mirrorLegacyScheme(json);
        postJs("__dataReady", json);
        mainHandler.post(() -> { if (ledgerScreen != null) ledgerScreen.reload(); });
    }

    /** D2：legacy prefs.scheme 归一化镜像到 lilcount.ui（不改 DB 旧值、不删键）。 */
    private void mirrorLegacyScheme(String json) {
        try {
            SharedPreferences sp = getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE);
            if (sp.contains("scheme")) return;
            org.json.JSONObject o = new org.json.JSONObject(json);
            org.json.JSONObject p = o.optJSONObject("prefs");
            if (p == null) return;
            Object v = p.opt("scheme");
            if (!(v instanceof String)) return;
            sp.edit().putString("scheme", SchemeKt.normalizeTheme((String) v)).apply();
        } catch (Throwable ignored) {
        }
    }

    /** C2：应用级 sink，不持有 Activity，重建后旧 run 的增量也能路由到新实例。 */
    private static final class AgentSinkProxy implements AgentSink {
        public void delta(String json) {
            MainActivity m = active;
            if (m != null) m.handleAgentDelta(json);
        }
        public void done(String json) {
            MainActivity m = active;
            if (m != null) m.handleAgentDone(json);
        }
        public void confirm(String json) {
            MainActivity m = active;
            if (m != null) m.handleAgentConfirm(json);
        }
        public void degraded(String json) {
            MainActivity m = active;
            if (m != null) m.handleAgentDegraded(json);
        }
    }

    private void handleAgentDelta(String json) {
        postJs("__agentDelta", json);
        if (agentScreen != null) agentScreen.onAgentDelta(json);
    }

    private void handleAgentDone(String json) {
        postJs("__agentDone", json);
        if (agentScreen != null) agentScreen.onAgentDone(json);
    }

    private void handleAgentConfirm(String json) {
        postJs("__agentConfirm", json);
        /* M6：确认卡只投一个全局承载（高于全屏页 / 侧边栏），不再双投给 AgentScreen + Sidebar。 */
        if (confirmCenter != null) confirmCenter.onCard(json);
    }

    private void handleAgentDegraded(String json) {
        postJs("__agentDegraded", json);
        if (agentScreen != null) agentScreen.onAgentDegraded(json);
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (handleIntent(intent) && web != null) {
            runLedger();
        }
        if (sidebar != null) sidebar.openFromIntent(intent);
    }

    private boolean handleIntent(Intent intent) {
        if (intent != null && "ledger".equals(intent.getStringExtra("open"))) {
            pendingLedger = true;
            return true;
        }
        return false;
    }

    private void runLedger() {
        pendingLedger = false;
        if (tabBar != null) {
            if (menuPopover != null && menuPopover.isOpen()) menuPopover.close();
            if (navState != null) navState.onTab(TabId.LEDGER);
            showTab(TabId.LEDGER);
            tabBar.selectSilently(TabId.LEDGER);
        } else if (agentScreen != null) {
            agentScreen.hideToLedger();
        }
        if (ledgerScreen != null) {
            ledgerScreen.openNewEntry();
            return;
        }
        web.evaluateJavascript("window.__openLedger && window.__openLedger()", null);
    }

    private void boot() {
        web = new WebView(this);
        /* S1 数据层（spec-s1-data §1 / §3.3）：首屏不阻塞，迁移在单线程 worker 上做，
           完成后经 __dataReady 回推快照。 */
        DataStore reusedDs = retainedDataStore;
        retainedDataStore = null;
        dataStore = reusedDs != null ? reusedDs : new DataStore(this, json -> dispatchDataReady(json));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setTextZoom(100);
        s.setSupportZoom(false);
        s.setBlockNetworkLoads(false);
        web.setBackgroundColor(getColor(R.color.t_bg));
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        web.addJavascriptInterface(new Bridge(), "Native");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                WebResourceResponse book = BookServer.serve(MainActivity.this, req.getUrl());
                if (book != null) return book;
                String path = req.getUrl().getPath();
                if (path == null || path.isEmpty() || "/".equals(path)) {
                    path = "/index.html";
                }
                String name = path.startsWith("/") ? path.substring(1) : path;
                try {
                    InputStream in = getAssets().open(name);
                    return new WebResourceResponse(mime(name), "utf-8", in);
                } catch (IOException e) {
                    return null;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                if (pendingLedger) {
                    web.postDelayed(new Runnable() {
                        public void run() { runLedger(); }
                    }, 260);
                }
                /* S3 W4：旧 `lilcount.reader` 进度导入新表 book_progress；旧键只读不删（C4）。 */
                web.evaluateJavascript(
                        "(function(){try{return localStorage.getItem('lilcount.reader')||''}catch(e){return ''}})()",
                        value -> ReaderProgress.INSTANCE.importLegacy(dataStore, value));
            }
        });
        /* S3 W1：一页一开关。flag.ledger 开 → 原生账本页压在 WebView 之上（旧页仍在，关开关即回退）。
           WebView 只能有一个父容器，所以先建 root 再 setContentView 一次。 */
        FrameLayout root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        if (UiFlags.ledger(this)) {
            ledgerScreen = new LedgerScreen(this, dataStore);
            root.addView(ledgerScreen, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            web.setVisibility(View.GONE);
        }
        rootView = root;
        setContentView(root);
        ThemeOverlay.INSTANCE.install(root);
        updater = new UpdateManager(this, web);
        /* S2 agent 运行时（spec-s2 §2）：构造点在 AgentWiring，桥只做一行转发。
           数据面经 DataStore.agentHost() 复用同一条写连接，这里不建第二套。 */
        AgentWiring reusedAgent = retainedAgent;
        retainedAgent = null;
        if (reusedAgent != null) {
            agent = reusedAgent;
        } else {
            agent = new AgentWiring(this, dataStore, new AgentSinkProxy());
            agent.onColdStart();
        }
        /* S3 W2：一页一开关。flag.agent 开 → 原生对话页压在最上层；旧 WebView 页仍在下面，关开关即回退。 */
        if (UiFlags.agent(this)) {
            agentScreen = new AgentScreen(this, agent, bookId -> BookStore.delete(this, bookId), () -> {
                if (sidebar != null) {
                    sidebar.openPage(SidebarPageId.SETTINGS);
                    return true;
                }
                return false;
            });
            root.addView(agentScreen, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        /* S3 W5：底部两 tab（账本 / agent）。两个原生页都在时才接管显隐；
           默认账本，agent 页初始 GONE（冷启动固定回账本，nav §1.1）。 */
        if (ledgerScreen != null && agentScreen != null) {
            agentScreen.setVisibility(View.GONE);
            navState = new NavState();
            tabBar = new TabBar(this, new TabState(), tab -> {
                onTabChosen(tab);
                return Unit.INSTANCE;
            });
            root.addView(tabBar, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                    android.view.Gravity.BOTTOM));
            if (UiFlags.sidebar(this)) {
                menuPopover = new MenuPopover(this);
                menuPopover.setListener(new MenuPopover.Listener() {
                    @Override public void onOpen() {
                        if (navState == null) return;
                        navState.setMenuOpen(true);
                        if (tabBar != null) tabBar.selectSilently(TabId.MENU);
                    }
                    @Override public void onClose() {
                        if (navState == null) return;
                        if (navState.closeMenu() && tabBar != null) tabBar.selectSilently(navState.getPageTab());
                    }
                    @Override public void onSelect(SidebarPageId id) {
                        if (navState != null) navState.onPageOpened(id);
                        if (menuPopover != null) menuPopover.setLastItem(id);
                        if (sidebar != null) sidebar.openPage(id);
                    }
                });
                root.addView(menuPopover, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
            /* 页面底边抬到 tab 栏上沿：账本 FAB 与 agent 输入框不被遮住 */
            tabBar.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
                if (menuPopover != null) menuPopover.syncAnchor(t);
                int h = b - t;
                if (h != tabBarHeight) {
                    tabBarHeight = h;
                    applyTabInset(h);
                }
            });
            TabBarOverlay.setListener(hidden -> {
                sheetOpen = hidden;
                updateTabVisibility();
                return Unit.INSTANCE;
            });
            showTab(TabId.LEDGER);
        }
        mountSidebar(root);
        mountNativeOverlays(root);
        mountConfirmCenter(root);
        replayPendingCards();
        /* 没有 tab 栏时 agent 页一挂上就是可见的：tab 语义在首次显示时进一次 */
        if (agentScreen != null && tabBar == null) agentScreen.onShown();
        /* 快捷方式「记一笔」启动带上 open=ledger：网页据此不自动弹更新层（spec §1） */
        web.loadUrl(ORIGIN + "index.html" + (pendingLedger ? "?open=ledger" : ""));
        maybeStartColdStartUpdate();
    }

    private void maybeStartColdStartUpdate() {
        if (coldStartRestore || !ColdStartUpdate.tryAcquireProcess()) return;
        final int myGen = ++coldStartGen;
        rootView.post(() -> {
            Thread t = new Thread(() -> {
                try {
                    final DataStore ds = dataStore;
                    if (ds != null && !ds.isReady()) for (int i = 0; i < 15 && !ds.isReady(); i++) Thread.sleep(100);
                    final String raw = UpdateManager.fetchJson(UPDATE_JSON_URL);
                    org.json.JSONObject p = ColdStartUpdate.readPrefObject(ds, ColdStartUpdate.PREF_PROMPT);
                    org.json.JSONObject ig = ColdStartUpdate.readPrefObject(ds, ColdStartUpdate.PREF_IGNORED);
                    final boolean eligible = ColdStartUpdate.shouldPrompt(raw, versionCode(),
                        ig != null ? ig.optInt("code", 0) : 0, p != null ? p.optInt("code", 0) : 0,
                        p != null ? p.optLong("at", 0L) : 0L, System.currentTimeMillis());
                    mainHandler.post(() -> {
                        if (myGen != coldStartGen || active != MainActivity.this || isDestroyed() || isFinishing() || !eligible) return;
                        if (isColdStartBusy(false)) {
                            org.json.JSONObject info = ColdStartUpdate.parse(raw);
                            if (info != null) try {
                                ColdStartUpdate.writePref(ds, ColdStartUpdate.PREF_HINT, new org.json.JSONObject()
                                    .put("code", info.optInt("versionCode", 0)).put("name", info.optString("versionName", ""))
                                    .put("json", raw).put("at", System.currentTimeMillis()));
                            } catch (Throwable ignored) {}
                        } else if (sidebar != null) sidebar.openUpdateFromColdStart(raw);
                    });
                } catch (Throwable ignored) {}
            }, "lilcount-coldstart-update");
            t.setDaemon(true); t.start();
        });
    }

    private boolean isColdStartBusy(boolean forceIme) {
        android.graphics.Rect r = new android.graphics.Rect();
        if (rootView != null) rootView.getWindowVisibleDisplayFrame(r);
        int dp120 = (int) (120 * getResources().getDisplayMetrics().density + 0.5f);
        boolean imeOpen = forceIme || (rootView != null && rootView.getHeight() > 0 && rootView.getHeight() - r.bottom > dp120);
        View f = getCurrentFocus() != null ? getCurrentFocus() : getWindow().getDecorView().findFocus();
        return ColdStartUpdate.isBusy(sheetOpen || TabBarOverlay.isAnyOpen(),
            (menuPopover != null && menuPopover.isOpen()) || (confirmCenter != null && confirmCenter.isOpen()) || (sidebar != null && sidebar.isOverlayBusy()),
            overlayOpen || nativeOverlayOpen || (sidebar != null && sidebar.isPageOpen()) || (readerScreen != null && readerScreen.isReaderOpen()) || (shareScreen != null && shareScreen.isShareOpen()),
            f instanceof android.widget.EditText, imeOpen,
            pendingLedger || (getIntent() != null && getIntent().getStringExtra("page") != null) || sidebar == null);
    }

    /** tab 回调：LEDGER / AGENT 切页；MENU 开合浮层（不切页）。 */
    private void onTabChosen(TabId tab) {
        if (navState == null) return;
        if (tab == TabId.MENU) {
            if (menuPopover == null) {
                if (tabBar != null) tabBar.selectSilently(navState.getSelected());
                return;
            }
            if (menuPopover.isOpen()) {
                menuPopover.close();
            } else {
                if (tabBar != null) menuPopover.syncAnchor(tabBar.getTop());
                SidebarPageId last = navState.getLastMenuItem();
                if (last != null) menuPopover.open(last); else menuPopover.open();
            }
            return;
        }
        navState.onTab(tab);
        if (menuPopover != null && menuPopover.isOpen()) menuPopover.close();
        if (tabBar != null) tabBar.selectSilently(navState.getSelected());
        showTab(tab);
    }

    /** 切 tab：只认 LEDGER / AGENT；MENU 不切页。 */
    private void showTab(TabId tab) {
        if (tab == TabId.MENU) return;
        boolean agentTab = tab == TabId.AGENT;
        if (agentScreen != null) {
            agentScreen.setVisibility(agentTab ? View.VISIBLE : View.GONE);
            if (agentTab) agentScreen.onShown();
        }
        if (ledgerScreen != null) ledgerScreen.setVisibility(agentTab ? View.GONE : View.VISIBLE);
    }

    /** 侧边栏 / 全屏页 / 弹层任一打开时收起 tab 栏（nav §1.3），全部关闭后恢复。 */
    private void updateTabVisibility() {
        if (tabBar == null) return;
        tabBar.setVisibility(overlayOpen || sheetOpen || nativeOverlayOpen ? View.GONE : View.VISIBLE);
    }

    /** tab 栏高度变了：账本 / agent 页让出底部这一条。 */
    private void applyTabInset(int height) {
        for (View v : new View[]{ledgerScreen, agentScreen}) {
            if (v == null) continue;
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) v.getLayoutParams();
            if (lp.bottomMargin == height) continue;
            lp.bottomMargin = height;
            v.setLayoutParams(lp);
        }
    }

    /** 返回后把 tab 栏与页面显隐对齐到同一状态（B4：只改 TabState 不回账本页会整屏空白）。 */
    private void syncTabAfterBack() {
        if (tabBar == null || navState == null) return;
        if (agentScreen != null && !agentScreen.isShowing()
                && navState.getPageTab() == TabId.AGENT && !navState.getMenuOpen()) {
            navState.onBackNoPage();
            showTab(navState.getPageTab());
        }
        tabBar.selectSilently(navState.getSelected());
    }

    /** S3 W3 挂载：只在这里建侧边栏与它的依赖，页面不碰 Activity。 */
    private void mountSidebar(FrameLayout root) {
        if (!UiFlags.sidebar(this)) return;
        SidebarDeps deps = new SidebarDeps(
                dataStore, versionName(), versionCode(),
                () -> { requestBookImport(); return Unit.INSTANCE; },
                () -> BookStore.listJson(this),
                (id, href, off, lim) -> BookStore.readChapterJson(this, id, href, off, lim),
                id -> { if (agent != null) agent.enqueueBook(id); return Unit.INSTANCE; },
                cb -> {
                    pendingDataCallback = cb;
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT)
                            .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "text/plain"}),
                            REQ_PICK_DATA);
                    return Unit.INSTANCE;
                },
                (id, title) -> { if (agent != null) agent.bookDeleteCard(id, title); return Unit.INSTANCE; },
                (cardId, button) -> agent == null ? "__ERR__" : agent.confirm(cardId, button),
                () -> UpdateManager.fetchJson(UPDATE_JSON_URL),
                json -> updater == null ? "__ERR__noupdater" : updater.startDownload(json),
                () -> updater == null ? "" : updater.downloadState(),
                () -> updater == null ? "__ERR__noupdater" : updater.cancel(),
                () -> updater == null ? "__ERR__noupdater" : updater.install(),
                () -> updater == null ? "__ERR__noupdater" : updater.openPermission(),
                (id, chapter) -> {
                    if (readerScreen != null) {
                        readerScreen.show(id, chapter);
                        nativeOverlayOpen = readerScreen.isReaderOpen();
                        updateTabVisibility();
                    }
                    return Unit.INSTANCE;
                },
                () -> {
                    if (shareScreen != null) {
                        shareScreen.show();
                        nativeOverlayOpen = shareScreen.isShareOpen();
                        updateTabVisibility();
                    }
                    return Unit.INSTANCE;
                },
                raw -> {
                    postJs("__updateIgnored", raw == null ? "" : raw);
                    return Unit.INSTANCE;
                }
        );
        /* C1：清空成功后切回账本空态，并清 agent / 确认卡 / 侧边栏 / 全屏页内存态。 */
        deps.setOnDataCleared(() -> { afterClearAllData(); return Unit.INSTANCE; });
        sidebar = new Sidebar(this, deps);
        root.addView(sidebar, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        /* 全屏页开合时隐藏底部 tab 栏，关闭后恢复；不影响菜单浮层 */
        sidebar.setOnOverlayChanged(over -> {
            boolean was = overlayOpen;
            overlayOpen = over;
            updateTabVisibility();
            if (shouldRefreshAgent(was, over, agentScreen != null && agentScreen.isShowing())) {
                agentScreen.refreshStatus();
            }
            return Unit.INSTANCE;
        });
        sidebar.setOnStackEmptied(() -> {
            if (navState == null) return Unit.INSTANCE;
            navState.onPageStackEmpty();
            showTab(navState.getPageTab());
            if (menuPopover != null) {
                SidebarPageId last = navState.getLastMenuItem();
                if (last != null) menuPopover.open(last); else menuPopover.open();
            }
            if (tabBar != null) tabBar.selectSilently(navState.getSelected());
            return Unit.INSTANCE;
        });
        sidebar.openFromIntent(getIntent());
    }

    /** W4：overlay 从开→关且 agent 页可见时才刷新。 */
    static boolean shouldRefreshAgent(boolean wasOverlayOpen, boolean overlayOpen, boolean agentShowing) {
        return wasOverlayOpen && !overlayOpen && agentShowing;
    }

    /** S3 W4：阅读器 / 分享卡全屏页。只在各自开关打开时创建；关掉就还是旧 WebView / canvas 页。 */
    private void mountNativeOverlays(FrameLayout root) {
        if (UiFlags.reader(this)) {
            readerScreen = new ReaderScreen(this, dataStore,
                    () -> BookStore.listJson(this),
                    (id, href, off, lim) -> BookStore.readChapterJson(this, id, href, off, lim),
                    (id, name) -> BookStore.resolve(new File(BookStore.dir(this), id), name),
                    id -> BookStore.delete(this, id),
                    () -> { requestBookImport(); return Unit.INSTANCE; },
                    () -> {
                        nativeOverlayOpen = false;
                        updateTabVisibility();
                        if (sidebar != null) sidebar.onContentChanged();
                        return Unit.INSTANCE;
                    });
            readerScreen.setAgentWiring(agent);
            root.addView(readerScreen, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
        if (UiFlags.share(this)) {
            shareScreen = new ShareCardScreen(this, dataStore,
                    () -> { nativeOverlayOpen = false; updateTabVisibility(); return Unit.INSTANCE; });
            root.addView(shareScreen, new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        }
    }

    /** M6：根层最后一个满屏容器托管 ConfirmCard，层级在 reader / share / sidebar 之上。 */
    private void mountConfirmCenter(FrameLayout root) {
        FrameLayout layer = new FrameLayout(this);
        layer.setTag("confirmCenterLayer");
        root.addView(layer, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        confirmCenter = new ConfirmCenter(
                layer,
                (cardId, button) -> agent == null ? "__ERR__" : agent.confirm(cardId, button),
                (card, button, raw) -> { onConfirmResult(card, button, raw); return Unit.INSTANCE; },
                () -> { toastRoot("最多 3 张待确认卡"); return Unit.INSTANCE; },
                () -> { toastRoot("处理失败，再试一次"); return Unit.INSTANCE; },
                () -> agentScreen != null && agentScreen.isShowing(),
                () -> sidebar != null
        );
        mainHandler.post(() -> {
            if (confirmCenter != null) {
                regConfirm = BackDispatcher.register(BackDispatcher.LEVEL_OVERLAY,
                        () -> confirmCenter != null && confirmCenter.onBack());
            }
        });
        if (agent != null) agent.setReaderConfirmHandler(json -> { if (confirmCenter != null) confirmCenter.onCard(json); });
    }

    /** C2：重建后把 CardRegistry 内存里的待确认卡重新挂到新的全局确认层。 */
    private void replayPendingCards() {
        if (confirmCenter == null || agent == null) return;
        try {
            org.json.JSONObject root = new org.json.JSONObject(agent.pendingCardsJson());
            org.json.JSONArray arr = root.optJSONArray("cards");
            if (arr == null) return;
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject card = arr.optJSONObject(i);
                if (card != null) confirmCenter.onCard(card.toString());
            }
        } catch (Throwable ignored) {
        }
    }

    /** C1：清空所有数据后的原生收尾（账本 tab 空态 + 清内存旧数据）。 */
    private void afterClearAllData() {
        if (confirmCenter != null) confirmCenter.clearAll();
        if (agent != null) agent.clearPendingCards();
        if (agentScreen != null) agentScreen.resetAll();
        if (readerScreen != null && readerScreen.isReaderOpen()) {
            readerScreen.close(true);
            nativeOverlayOpen = false;
            updateTabVisibility();
        }
        if (shareScreen != null && shareScreen.isShareOpen()) {
            shareScreen.close();
            nativeOverlayOpen = false;
            updateTabVisibility();
        }
        if (sidebar != null) sidebar.closeAllPages();
        if (menuPopover != null && menuPopover.isOpen()) menuPopover.close();
        if (navState != null) {
            navState.setMenuOpen(false);
            navState.setLastMenuItem(SidebarPageId.STATS);
            navState.setPageTab(TabId.LEDGER);
        }
        if (tabBar != null) {
            showTab(TabId.LEDGER);
            tabBar.selectSilently(TabId.LEDGER);
        } else if (agentScreen != null) {
            agentScreen.hideToLedger();
        }
        if (ledgerScreen != null) ledgerScreen.reload();
    }

    private void toastRoot(String msg) {
        if (rootView != null) Toast.INSTANCE.show(rootView, msg);
    }

    private void addSystemMessage(String msg) {
        if (agentScreen != null) agentScreen.addSystemMessage(msg);
    }

    private void addMsgUnlessReader(boolean fromReader, String msg) { if (!fromReader) addSystemMessage(msg); }

    /** M6：确认卡结果处理（语义同 AgentScreen），再刷新侧边栏当前页。 */
    private void onConfirmResult(ConfirmCardData card, String button, String raw) {
        boolean fromReader = card.getRunId() != null && card.getRunId().startsWith("rr");
        org.json.JSONObject o = null;
        try { o = new org.json.JSONObject(raw); } catch (Throwable ignored) {}
        Object mirror = o == null ? null : o.opt("mirror");
        if (mirror instanceof String && !((String) mirror).isEmpty()) postJs("__agentMirror", (String) mirror);
        if ("cancel".equals(button)) {
            String msg = "";
            switch (card.getKind()) {
                case "ledger": msg = "未记账"; break;
                case "memory": msg = "没记住"; break;
                case "proposal": msg = "方案未改动"; break;
                case "book_delete": msg = "没删"; break;
                default: break;
            }
            if (!msg.isEmpty()) addMsgUnlessReader(fromReader, msg);
            toastRoot("已取消");
        } else {
            String kind = o == null ? "" : o.optString("kind", "");
            if ("ledger".equals(kind)) {
                addMsgUnlessReader(fromReader, "已记下");
                toastRoot("已记下");
            } else if ("memory".equals(kind)) {
                boolean keep = "keep".equals(button);
                addMsgUnlessReader(fromReader, keep ? "已放入待处理 · 去记忆页查看" : "记住了");
                toastRoot(keep ? "先放着" : "记住了");
            } else if ("proposal".equals(kind)) {
                addMsgUnlessReader(fromReader, "方案已更新到 v" + o.optInt("version", 0) + " · 查看");
                toastRoot("方案已更新");
            } else if ("book_delete".equals(kind)) {
                String book = o.optString("book", "");
                if (!book.isEmpty()) {
                    if (BookStore.delete(this, book)) {
                        if (agent != null) agent.dropBookIndex(book);
                        addMsgUnlessReader(fromReader, "已删除这本书");
                        toastRoot("已删除");
                    } else {
                        toastRoot("删不掉，再试一次");
                    }
                }
            } else {
                toastRoot("完成");
            }
        }
        if (sidebar != null) sidebar.onContentChanged();
        if (ledgerScreen != null && "ledger".equals(card.getKind())) ledgerScreen.reload();
    }

    private void requestBookImport() {
        if (importing) return;
        importing = true;
        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain",
                        "application/epub+zip", "application/zip", "application/octet-stream"}), REQ_PICK_BOOK);
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "";
        }
    }

    private int versionCode() {
        try {
            PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
            return pi.versionCode;
        } catch (Throwable t) {
            return 0;
        }
    }

    private static String mime(String name) {
        if (name.endsWith(".html")) return "text/html";
        if (name.endsWith(".js")) return "application/javascript";
        if (name.endsWith(".css")) return "text/css";
        if (name.endsWith(".json")) return "application/json";
        if (name.endsWith(".png")) return "image/png";
        if (name.endsWith(".jpg")) return "image/jpeg";
        if (name.endsWith(".svg")) return "image/svg+xml";
        if (name.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    /** 网页 ↔ 原生 */
    public class Bridge {

        @JavascriptInterface
        public String saveImage(String dataUrl) {
            try {
                int comma = dataUrl.indexOf(',');
                String b64 = comma > 0 ? dataUrl.substring(comma + 1) : dataUrl;
                byte[] bytes = Base64.decode(b64, Base64.DEFAULT);
                ContentValues v = new ContentValues();
                v.put(MediaStore.Images.Media.DISPLAY_NAME, "LilCount-" + System.currentTimeMillis() + ".png");
                v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                if (Build.VERSION.SDK_INT >= 29) {
                    v.put(MediaStore.Images.Media.RELATIVE_PATH,
                            Environment.DIRECTORY_PICTURES + "/LilCount");
                    v.put(MediaStore.Images.Media.IS_PENDING, 1);
                }
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                if (uri == null) return "err";
                OutputStream out = getContentResolver().openOutputStream(uri);
                out.write(bytes);
                out.close();
                if (Build.VERSION.SDK_INT >= 29) {
                    v.clear();
                    v.put(MediaStore.Images.Media.IS_PENDING, 0);
                    getContentResolver().update(uri, v, null, null);
                }
                return "ok";
            } catch (Throwable t) {
                Log.e("LilCount", "saveImage", t);
                return "err";
            }
        }

        @JavascriptInterface
        public void updateWidget(String json) {
            try {
                getSharedPreferences("widget", Context.MODE_PRIVATE).edit()
                        .putString("data", json).apply();
                new Handler(Looper.getMainLooper()).post(new Runnable() {
                    public void run() { WidgetProvider.refresh(MainActivity.this); }
                });
            } catch (Throwable t) {
                Log.e("LilCount", "updateWidget", t);
            }
        }

        @JavascriptInterface
        public void finishApp() {
            runOnUiThread(new Runnable() {
                public void run() { finish(); }
            });
        }

        /** 网页里直接请求会有跨域限制，统一走原生 */
        @JavascriptInterface
        public String httpGet(String url) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(url).openConnection();
                c.setConnectTimeout(8000);
                c.setReadTimeout(8000);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36");
                c.setRequestProperty("Referer", "https://fund.eastmoney.com/");
                int code = c.getResponseCode();
                InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
                if (in == null) return "__ERR__http" + code;
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return new String(bo.toByteArray(), "UTF-8");
            } catch (Throwable t) {
                return "__ERR__" + t.getMessage();
            } finally {
                if (c != null) c.disconnect();
            }
        }

        @JavascriptInterface
        public String readText(String path) {
            try {
                File f = new File(path);
                if (!f.exists() || f.length() > 512 * 1024) return "__ERR__nofile";
                FileInputStream in = new FileInputStream(f);
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
                in.close();
                return new String(bo.toByteArray(), "UTF-8");
            } catch (Throwable t) {
                return "__ERR__" + t.getMessage();
            }
        }

        /** 跟随主题 token 改状态栏/导航栏颜色；复用 applySystemBars（按当前 uiMode 置/清 light flags） */
        @JavascriptInterface
        public void setScheme(final String scheme) {
            runOnUiThread(new Runnable() {
                public void run() {
                    applySystemBars();
                }
            });
        }

        @JavascriptInterface
        public String platform() {
            return "android";
        }

        /* ---------------- 应用内更新（spec §8.3，签名固定） ---------------- */

        @JavascriptInterface
        public String checkUpdate(final String url) {
            /* 异步：HTTP 在原生线程跑，结果经 __updateCheck 回推，
               JS 主线程不被 DNS / 连接 / 读取阻塞（spec §3.1 / 评审第 3 条）。
               保留同步返回值作兼容：本轮仍为 __ASYNC__。 */
            Thread t = new Thread(new Runnable() {
                public void run() {
                    final String result = UpdateManager.fetchJson(url);
                    mainHandler.post(new Runnable() {
                        public void run() {
                            try {
                                web.evaluateJavascript(
                                        "window.__updateCheck && window.__updateCheck(" +
                                                org.json.JSONObject.quote(result) + ")", null);
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            }, "lilcount-updatecheck");
            t.setDaemon(true);
            t.start();
            return "__ASYNC__";
        }

        @JavascriptInterface
        public String appVersion() {
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                return pi.versionName == null ? "" : pi.versionName;
            } catch (Throwable t) {
                return "";
            }
        }

        @JavascriptInterface
        public int appVersionCode() {
            try {
                PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
                if (Build.VERSION.SDK_INT >= 28) return (int) pi.getLongVersionCode();
                return pi.versionCode;
            } catch (Throwable t) {
                return 0;
            }
        }

        @JavascriptInterface
        public String startDownload(String json) {
            return updater == null ? "__ERR__noupdater" : updater.startDownload(json);
        }

        @JavascriptInterface
        public String downloadState() {
            return updater == null
                    ? "{\"state\":\"idle\",\"done\":0,\"total\":0,\"err\":\"\",\"versionCode\":0,\"versionName\":\"\"}"
                    : updater.downloadState();
        }

        @JavascriptInterface
        public String cancelDownload() {
            return updater == null ? "ok" : updater.cancel();
        }

        @JavascriptInterface
        public String installApk() {
            return updater == null ? "__ERR__noupdater" : updater.install();
        }

        @JavascriptInterface
        public String openInstallPermission() {
            return updater == null ? "__ERR__noupdater" : updater.openPermission();
        }

        @JavascriptInterface public String pickBook() {
            if (importing) return "__ERR__busy";
            importing = true;
            startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                    .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"text/plain",
                            "application/epub+zip", "application/zip", "application/octet-stream"}), REQ_PICK_BOOK);
            return "__ASYNC__";
        }

        @JavascriptInterface public String listBooks() { return BookStore.listJson(MainActivity.this); }
        @JavascriptInterface public String readChapter(String id, String href, int offset, int limit) {
            return BookStore.readChapterJson(MainActivity.this, id, href, offset, limit);
        }
        @JavascriptInterface public String deleteBook(String id) {
            if (!BookStore.delete(MainActivity.this, id)) return "__ERR__io";
            if (agent != null) {
                try { agent.dropBookIndex(id); } catch (Throwable ignored) {}
            }
            return "ok";
        }

        /* ---------------- S2 agent 桥（spec-s2 §2 表，语义固定） ---------------- */

        /** 用户输入：立即返回 {"runId":…}；已有 run 时 ERROR E_BUSY。 */
        @JavascriptInterface
        public String agentSend(String text) {
            return agent == null ? "ERROR E_DENY: 运行时未就绪\nhint: 重启 App 再试"
                    : agent.send(text == null ? "" : text);
        }

        /** 取消当前流：已出文本保留。 */
        @JavascriptInterface
        public String agentCancel(String runId) {
            return agent == null ? "ok" : agent.cancel(runId == null ? "" : runId);
        }

        /** 确认卡结果：buttonId ∈ cancel/keep/accept；返回里的 mirror 由网页写回 lilcount.v1。 */
        @JavascriptInterface
        public String agentConfirmResult(String cardId, String buttonId) {
            return agent == null ? "ERROR E_DENY: 运行时未就绪"
                    : agent.confirm(cardId == null ? "" : cardId, buttonId == null ? "cancel" : buttonId);
        }

        /** 设置面（只给 key 的后 4 位，不回填明文）。 */
        @JavascriptInterface
        public String agentSettings() {
            return agent == null ? "{}" : agent.settings();
        }

        /** 保存设置；返回 {"ok":true,"mirror":"<lilcount.v1 原文>"}。 */
        @JavascriptInterface
        public String agentSettingsSave(String json) {
            return agent == null ? "ERROR E_DENY: 运行时未就绪"
                    : agent.saveSettings(json == null ? "{}" : json);
        }

        /** 进 agent tab：记忆衰减一次 + 补推内存里已有的确认卡（spec §8.3 / §10）。 */
        @JavascriptInterface
        public String agentTabOpen() {
            if (agent != null) agent.onTabOpen();
            return "ok";
        }

        /** 网页重载后从 agent_msg 恢复对话（spec §15）。 */
        @JavascriptInterface
        public String agentHistory(String limit) {
            int n = 40;
            try { n = Integer.parseInt(limit); } catch (Throwable ignored) {}
            return agent == null ? "{\"messages\":[]}" : agent.history(n);
        }

        /** 首次外发告知（spec §14.3）：未设置过 consent 时网页弹一次。 */
        @JavascriptInterface
        public String agentConsent() {
            return agent == null ? "ok" : agent.consent();
        }

        /** 书籍索引入队（spec §7.1：导入完成后静默建索引）。 */
        @JavascriptInterface
        public String agentEnqueueBook(String bookId) {
            if (agent != null) agent.enqueueBook(bookId == null ? "" : bookId);
            return "ok";
        }

        @JavascriptInterface
        public String agentIndexStatus() {
            return agent == null ? "{\"books\":[]}" : agent.indexStatus();
        }

        /** 删书确认卡（split §8 S2-2）：返回 {"card":"<cardId>"} 或 ERROR。 */
        @JavascriptInterface
        public String agentBookDeleteCard(String bookId, String title) {
            return agent == null ? "ERROR E_DENY: 运行时未就绪"
                    : agent.bookDeleteCard(bookId == null ? "" : bookId, title == null ? "" : title);
        }

        /** 主动指正角标文本（spec §12）：无内容返回空串。 */
        @JavascriptInterface
        public String agentBadge() {
            return agent == null ? "" : agent.proactiveBadge();
        }

        /** S1 遗留 2 取「经桥读快照」：导出前拿库里的真值，镜像落后时不再导旧数据（spec-s1 §3.5）。 */
        @JavascriptInterface
        public String dataSnapshot() {
            return dataStore == null ? "" : dataStore.snapshot();
        }

        /* ---------------- S1 数据层桥（spec-s1-data §1，0/1 参、全返回字符串） ---------------- */

        @JavascriptInterface
        public String dataBootstrap(String raw) {
            return dataStore == null ? "queued" : dataStore.dataBootstrap(raw == null ? "" : raw);
        }

        @JavascriptInterface
        public String dataApply(String opJson) {
            return dataStore == null ? "error" : dataStore.dataApply(opJson == null ? "" : opJson);
        }

        @JavascriptInterface
        public String dataRollback() {
            if (dataStore != null) dataStore.dataRollback();
            return "ok";
        }

        @JavascriptInterface
        public String dataEnable(String raw) {
            return dataStore == null ? "error" : dataStore.dataEnable(raw == null ? "" : raw);
        }

        @JavascriptInterface
        public String dataMode() {
            return dataStore == null ? "sqlite" : dataStore.mode();
        }

        @JavascriptInterface
        public String sqlQuery(String sql) {
            return dataStore == null ? "ERROR E_DENY: 数据层未初始化\n" + SqlTool.HINT
                    : dataStore.sqlQuery(sql == null ? "" : sql);
        }

        /** 隐藏手势确认框（spec §4 两条文案）：payload={"action":"rollback"} 或 {"action":"enable","raw":"..."}；
         * 确认后调同一组 DataStore.dataRollback()/dataEnable(raw) 并 toast；返回 "ok"/"cancel"。 */
        @JavascriptInterface
        public String dataConfirm(String payload) {
            final DataStore ds = dataStore;
            if (ds == null) return "cancel";
            final String action;
            final String raw;
            try {
                org.json.JSONObject o = new org.json.JSONObject(payload == null ? "" : payload);
                action = o.optString("action", "");
                raw = o.optString("raw", "");
            } catch (Throwable t) {
                return "cancel";
            }
            final boolean isRollback = "rollback".equals(action);
            if (!isRollback && !"enable".equals(action)) return "cancel";
            if (isRollback && "local".equals(ds.mode())) return "cancel";
            if (!isRollback && !"local".equals(ds.mode())) return "ok";
            final String[] res = {"cancel"};
            final CountDownLatch latch = new CountDownLatch(1);
            final String r = raw == null ? "" : raw;
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    AlertDialog d = new AlertDialog.Builder(MainActivity.this)
                            .setMessage(isRollback
                                    ? "改用旧存储？本地数据库会被删除，账目仍保留。"
                                    : "重新启用本地数据库？会从当前账目重建。")
                            .setPositiveButton(isRollback ? "改用旧存储" : "启用", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    if (isRollback) ds.dataRollback();
                                    else ds.dataEnable(r);
                                    android.widget.Toast.makeText(MainActivity.this,
                                            isRollback ? "已切回旧存储" : "已启用本地数据库",
                                            android.widget.Toast.LENGTH_SHORT).show();
                                    res[0] = "ok";
                                }
                            })
                            .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                                @Override
                                public void onClick(DialogInterface dialog, int which) {
                                    res[0] = "cancel";
                                }
                            })
                            .create();
                    d.setOnDismissListener(new DialogInterface.OnDismissListener() {
                        @Override
                        public void onDismiss(DialogInterface dialog) { latch.countDown(); }
                    });
                    d.show();
                }
            });
            try {
                latch.await();
            } catch (InterruptedException ignored) {
                return "cancel";
            }
            return res[0];
        }
    }

    /**
     * 导入收尾的 UI 刷新（W6）：导入线程只做 IO / 解析，书架重建等 View 操作必须回主线程。
     * 抽成可注入 Handler 的小类，单测能断言“刷新不在导入线程上直接跑”。
     */
    static final class ImportUi {
        private final Handler main;

        ImportUi(Handler main) {
            this.main = main;
        }

        void afterImport(Runnable ui) {
            main.post(ui);
        }
    }

    @Override
    public void onBackPressed() {
        /* nav §1.4 唯一五级返回栈：原生页在时先问 BackDispatcher，第 5 层才交系统退出 */
        if (BackDispatcher.dispatch()) {
            syncTabAfterBack();
            return;
        }
        if (agentScreen != null && agentScreen.isShowing()) {
            agentScreen.hideToLedger();
            syncTabAfterBack();
            return;
        }
        if (ledgerScreen != null) {
            finish();
            return;
        }
        if (web != null) {
            web.evaluateJavascript("window.__back && window.__back()", null);
        }
    }

    @Override
    protected void onDestroy() {
        if (active == this) active = null;
        coldStartGen++;
        boolean keepRuntime = keepRuntimeOnDestroy;
        keepRuntimeOnDestroy = false;
        if (keepRuntime) {
            retainedAgent = agent;
            retainedDataStore = dataStore;
        } else {
            retainedAgent = null;
            retainedDataStore = null;
        }
        if (updater != null) {
            updater.detach();
            updater = null;
        }
        agent = null;
        agentScreen = null;
        if (regConfirm != null) {
            regConfirm.cancel();
            regConfirm = null;
        }
        if (confirmCenter != null) {
            confirmCenter.dismiss();
            confirmCenter = null;
        }
        readerScreen = null;
        shareScreen = null;
        sidebar = null;
        TabBarOverlay.setListener(null);
        TabBarOverlay.reset();
        tabBar = null;
        navState = null;
        menuPopover = null;
        overlayOpen = false;
        sheetOpen = false;
        nativeOverlayOpen = false;
        pendingDataCallback = null;
        rootView = null;
        ledgerScreen = null;
        if (dataStore != null) {
            if (!keepRuntime) dataStore.shutdown();   // 主题 recreate 暂时保留连接，正常销毁才关库
            dataStore = null;
        }
        if (web != null) {
            web.destroy();
            web = null;
            importing = false;
        }
        super.onDestroy();
    }
}
