package com.orangefish.lilcount
import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import com.orangefish.lilcount.ui.BackDispatcher
import com.orangefish.lilcount.ui.Sidebar
import com.orangefish.lilcount.ui.TabBarOverlay
import com.orangefish.lilcount.ui.pages.SettingsPage
import com.orangefish.lilcount.ui.pages.SidebarDeps
import com.orangefish.lilcount.ui.pages.UpdatePage
import java.io.File
import java.lang.reflect.InvocationTargetException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.jvm.functions.Function1
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class UpdateColdStartTest {
    private lateinit var appCtx: Context
    private var ds: DataStore? = null
    private val sha = "a".repeat(64)
    private val readyRaw = "{\"state\":\"ready\"}"
    private val intT = Int::class.javaPrimitiveType!!; private val longT = Long::class.javaPrimitiveType!!; private val boolT = Boolean::class.javaPrimitiveType!!
    @Before fun setUp() {
        ColdStartUpdate.resetForTest(); appCtx = RuntimeEnvironment.getApplication()
        for (s in listOf("", "-wal", "-shm")) File(appCtx.filesDir, "lilcount.db$s").delete()
        appCtx.getSharedPreferences("lilcount.data", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle(); shadowOf(appCtx.packageManager).setCanRequestPackageInstalls(false)
        ColdStartUpdate.resetForTest(); BackDispatcher.reset(); TabBarOverlay.reset(); ds?.shutdown(); ds = null
    }
    private fun m(t: Any, n: String, ty: Array<Class<*>>, vararg a: Any?): Any? = try {
        t.javaClass.getDeclaredMethod(n, *ty).apply { isAccessible = true }.invoke(t, *a)
    } catch (e: Throwable) { throw AssertionError("seam missing or failed: $n", (e as? InvocationTargetException)?.targetException ?: e) }
    private fun fld(t: Any, n: String) = t.javaClass.getDeclaredField(n).apply { isAccessible = true }
    private fun cs(n: String, ty: Array<Class<*>>, vararg a: Any?) = m(ColdStartUpdate, n, ty, *a)
    private fun seed(p: UpdatePage, raw: String) = p.seedAvailable(raw)
    private fun perm(p: UpdatePage, can: Boolean, st: String) = p.applyInstallPermission(can, st)
    private fun tvs(v: View): List<TextView> = when (v) { is TextView -> listOf(v); is ViewGroup -> (0 until v.childCount).flatMap { tvs(v.getChildAt(it)) }; else -> emptyList() }
    private fun btnText(p: UpdatePage): String = tvs(p).first { it.contentDescription == it.text.toString() && it.text.toString() in setOf("下载", "取消下载", "安装", "去设置", "检查更新", "重试") }.text.toString()
    private fun store(): DataStore {
        ds?.let { return it }; val latch = CountDownLatch(1)
        val s = DataStore(appCtx) { latch.countDown() }; s.dataBootstrap("""{"ledger":[],"portfolio":[],"prefs":{}}""")
        assertTrue(latch.await(15, TimeUnit.SECONDS)); assertTrue(s.isReady); ds = s; return s
    }
    private fun deps(st: String = """{"state":"idle"}""", check: () -> String = { "__ERR__noupdater" }) = SidebarDeps(store(), "0.41.3", 46, updateCheck = check, updateState = { st })
    private fun good(code: Int = 47) = JSONObject().put("versionCode", code).put("versionName", "0.41.4").put("sha256", sha).put("oss", JSONObject().put("url", "https://example.com/a.apk")).toString()
    private fun hint(at: Long) = JSONObject().put("code", 47).put("name", "0.41.4").put("json", good()).put("at", at)
    private fun readHint(now: Long) = cs("readHint", arrayOf(DataStore::class.java, intT, longT), store(), 46, now) as? JSONObject
    private fun decide(raw: String, busy: Boolean, now: Long, open: (String) -> Boolean) = cs("decide", arrayOf(String::class.java, intT, DataStore::class.java, boolT, longT, Function1::class.java), raw, 46, store(), busy, now, open) as Boolean
    private fun write(k: String, v: Any?) = ColdStartUpdate.writePref(store(), k, v)
    private fun read(k: String) = ColdStartUpdate.readPrefObject(store(), k)
    private fun pumpUntil(ms: Long = 4000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !cond()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        shadowOf(Looper.getMainLooper()).idle(); return cond()
    }
    @Test fun parseAndProcessGate() {
        assertEquals("https://example.com/a.apk", ColdStartUpdate.parse(good())!!.optString("url"))
        val git = JSONObject(good()).put("oss", JSONObject()).put("github", JSONObject().put("url", " https://gh/x.apk ")).toString()
        assertEquals("https://gh/x.apk", ColdStartUpdate.parse(git)!!.optString("url"))
        fun m(k: String, v: Any?) = JSONObject(good()).put(k, v).toString()
        val bad = listOf(null, "__ERR__offline", "", "not json", "[]", "{}", m("versionCode", "47"), m("versionCode", 46.5), m("versionCode", 0), m("sha256", "bad"), m("oss", JSONObject()))
        for (b in bad) { assertNull("bad: $b", ColdStartUpdate.parse(b)); assertFalse(ColdStartUpdate.shouldPrompt(b, 46, 0, 0, 0L, 1L)) }
        assertTrue(ColdStartUpdate.tryAcquireProcess()); assertFalse(ColdStartUpdate.tryAcquireProcess())
        ColdStartUpdate.resetForTest(); assertTrue(ColdStartUpdate.tryAcquireProcess())
    }
    @Test fun isColdStartBusyRealSeam() {
        val act = Robolectric.buildActivity(MainActivity::class.java).get()
        assertTrue(m(act, "isColdStartBusy", arrayOf(boolT), false) as Boolean)
        fld(act, "sidebar").set(act, Sidebar(act, deps()))
        assertFalse(m(act, "isColdStartBusy", arrayOf(boolT), false) as Boolean)
        assertTrue(m(act, "isColdStartBusy", arrayOf(boolT), true) as Boolean)
    }
    @Test fun maybeStartColdStartConsumesGate() {
        val act = Robolectric.buildActivity(MainActivity::class.java).get()
        fld(act, "coldStartRestore").setBoolean(act, true)
        m(act, "maybeStartColdStartUpdate", emptyArray()); assertTrue(ColdStartUpdate.tryAcquireProcess())
        ColdStartUpdate.resetForTest(); fld(act, "coldStartRestore").setBoolean(act, false); fld(act, "rootView").set(act, FrameLayout(appCtx))
        m(act, "maybeStartColdStartUpdate", emptyArray()); assertFalse(ColdStartUpdate.tryAcquireProcess())
        fld(act, "coldStartGen").setInt(act, fld(act, "coldStartGen").getInt(act) + 1)
    }
    @Test fun migrateLegacyIgnoredOnce() {
        val now = System.currentTimeMillis(); val legacy = "{\"code\":47,\"name\":\"0.41.4\"}"
        assertFalse(cs("migrateLegacyIgnored", arrayOf(DataStore::class.java, String::class.java), store(), "bad json") as Boolean); assertNull(read("updateIgnored"))
        assertTrue(cs("migrateLegacyIgnored", arrayOf(DataStore::class.java, String::class.java), store(), legacy) as Boolean)
        assertEquals(47, read("updateIgnored")!!.optInt("code")); assertFalse(ColdStartUpdate.shouldPrompt(good(47), 46, 47, 0, 0, now))
        assertTrue(write("updateIgnored", JSONObject.NULL))
        assertTrue(cs("migrateLegacyIgnored", arrayOf(DataStore::class.java, String::class.java), store(), legacy) as Boolean); assertNull(read("updateIgnored"))
        assertTrue(write("updateIgnored", JSONObject().put("code", 48)))
        assertTrue(cs("migrateLegacyIgnored", arrayOf(DataStore::class.java, String::class.java), store(), legacy) as Boolean); assertEquals(48, read("updateIgnored")!!.optInt("code"))
    }
    @Test fun decideBusyAndFallbackWritesHint() {
        var calls = 0; val openTrue: (String) -> Boolean = { calls++; true }; val now = System.currentTimeMillis()
        assertTrue(decide(good(47), true, now, openTrue)); assertEquals(0, calls); assertNotNull(read("updateHint")); assertNull(read("updatePrompt"))
        assertTrue(write("updateHint", JSONObject.NULL)); assertTrue(decide(good(47), false, now, { false })); assertNotNull(read("updateHint"))
        assertTrue(write("updateHint", JSONObject.NULL)); assertTrue(decide(good(47), false, now, openTrue)); assertEquals(1, calls); assertNull(read("updateHint"))
        assertTrue(write("updateIgnored", JSONObject().put("code", 47))); assertFalse(decide(good(47), false, now, openTrue)); assertEquals(1, calls); assertNull(read("updateHint"))
    }
    @Test fun prompt24hPersistedLoop() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sb = Sidebar(act, deps()); act.setContentView(sb)
        assertTrue(sb.openUpdateFromColdStart(good(47))); assertTrue(sb.isPageOpen())
        val p = read("updatePrompt")!!; assertEquals(47, p.optInt("code")); assertTrue(p.optLong("at") > 0)
        val at = p.optLong("at"); var spy = 0; val open: (String) -> Boolean = { spy++; true }
        assertFalse(decide(good(47), false, at + ColdStartUpdate.INTERVAL_MS - 1, open)); assertEquals(0, spy); assertNull(read("updateHint"))
        assertTrue(decide(good(47), false, at + ColdStartUpdate.INTERVAL_MS, open)); assertEquals(1, spy)
    }
    @Test fun needPermissionProtectedFromSeed() {
        val p = UpdatePage(appCtx, deps(readyRaw)); p.attach(); perm(p, false, readyRaw)
        assertEquals("去设置", btnText(p)); assertFalse(seed(p, good())); assertEquals("去设置", btnText(p))
        val pv = UpdatePage(appCtx, deps("{\"state\":\"verifying\"}")); pv.attach(); perm(pv, true, "{\"state\":\"verifying\"}")
        assertEquals("正在校验", tvs(pv).first { it.contentDescription == "正在校验" || it.text == "正在校验" }.text.toString())
    }
    @Test fun coldStartOpenPreflightNoResidue() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sb = Sidebar(act, deps()); act.setContentView(sb)
        assertFalse(sb.openUpdateFromColdStart(good(45))); assertFalse(sb.isPageOpen())
        assertTrue(write("updateIgnored", JSONObject().put("code", 47)))
        assertFalse(sb.openUpdateFromColdStart(good(47))); assertFalse(sb.isPageOpen())
    }
    @Test fun hintTtlAndConsumption() {
        val now = System.currentTimeMillis()
        assertTrue(write("updateHint", hint(now - 7 * 24 * 60 * 60 * 1000))); assertNull(readHint(now))
        assertEquals("检查更新", tvs(SettingsPage(appCtx, deps()).apply { attach() }).first { it.tag == "settings-update-value" }.text.toString())
        assertTrue(write("updateHint", hint(0))); assertNull(readHint(now))
        assertTrue(write("updateHint", hint(now - 3600_000))); assertNotNull(readHint(now))
        assertEquals("有新版本 v0.41.4", tvs(SettingsPage(appCtx, deps()).apply { attach() }).first { it.tag == "settings-update-value" }.text.toString())
        val up = UpdatePage(appCtx, deps()).apply { attach() }; assertEquals("下载", btnText(up)); assertNull(read("updateHint"))
    }
    @Test fun permissionOnPageResumeApi34() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val p = UpdatePage(act, deps(readyRaw)); act.setContentView(p); p.attach(); assertTrue(p.isAttachedToWindow)
        shadowOf(act.packageManager).setCanRequestPackageInstalls(false); perm(p, false, readyRaw)
        shadowOf(act.packageManager).setCanRequestPackageInstalls(true); p.onPageResume(); assertEquals("安装", btnText(p))
        shadowOf(act.packageManager).setCanRequestPackageInstalls(false); p.onPageResume(); assertEquals("去设置", btnText(p))
    }
    @Test @Config(sdk = [25]) fun permissionOnPageResumeApi25() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get(); val p = UpdatePage(act, deps(readyRaw)); act.setContentView(p); p.attach()
        p.onPageResume(); assertEquals("安装", btnText(p))
    }
    @Test fun manualCheckSemanticsUnchanged() {
        var raw = "__ERR__offline"
        val p = UpdatePage(appCtx, deps(check = { raw })).apply { attach() }
        tvs(p).first { it.text == "检查更新" }.performClick()
        assertTrue(pumpUntil { tvs(p).any { v -> v.text == "连不上更新服务器" } && btnText(p) == "重试" })
        assertTrue(write("updateIgnored", JSONObject().put("code", 47))); raw = good()
        tvs(p).first { it.text == "重试" }.performClick()
        assertTrue(pumpUntil { tvs(p).any { v -> v.text == "恢复提醒" } && btnText(p) == "下载" })
    }
}
