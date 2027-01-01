package com.orangefish.lilcount
import android.app.Activity
import android.content.Context
import android.os.Looper
import android.view.View
import android.view.ViewGroup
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
    private val readyRaw = """{"state":"ready"}"""

    @Before fun setUp() {
        appCtx = RuntimeEnvironment.getApplication()
        for (s in listOf("", "-wal", "-shm")) File(appCtx.filesDir, "lilcount.db$s").delete()
        appCtx.getSharedPreferences("lilcount.data", Context.MODE_PRIVATE).edit().clear().commit()
    }
    @After fun tearDown() {
        shadowOf(Looper.getMainLooper()).idle()
        BackDispatcher.reset(); TabBarOverlay.reset()
        ds?.shutdown(); ds = null
    }
    private fun seam(b: () -> Any?): Any? = try { b() } catch (t: Throwable) {
        throw AssertionError("seam missing or failed", (t as? InvocationTargetException)?.targetException ?: t)
    }
    private fun cs(name: String, types: Array<out Class<*>?>, vararg a: Any?): Any? = seam {
        val c = Class.forName("com.orangefish.lilcount.ColdStartUpdate")
        c.getMethod(name, *types.map { it as Class<*> }.toTypedArray()).invoke(c.getField("INSTANCE").get(null), *a)
    }
    private fun inst(target: Any, name: String, types: Array<out Class<*>?>, vararg a: Any?): Any? = seam {
        target.javaClass.getMethod(name, *types.map { it as Class<*> }.toTypedArray()).invoke(target, *a)
    }
    private fun csParse(raw: String?) = cs("parse", arrayOf(String::class.java), raw) as? JSONObject
    private fun csShould(raw: String?, i: Int, ig: Int, lc: Int, la: Long, now: Long) = cs("shouldPrompt",
        arrayOf(String::class.java, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Long::class.javaPrimitiveType, Long::class.javaPrimitiveType), raw, i, ig, lc, la, now) as Boolean
    private fun csRead(k: String, s: DataStore? = ds) = cs("readPrefObject", arrayOf(DataStore::class.java, String::class.java), s, k) as? JSONObject
    private fun csWrite(k: String, v: Any?) = cs("writePref", arrayOf(DataStore::class.java, String::class.java, Any::class.java), store(), k, v) as Boolean
    private fun seed(p: UpdatePage, raw: String) = inst(p, "seedAvailable", arrayOf(String::class.java), raw) as Boolean
    private fun perm(p: UpdatePage, can: Boolean, st: String) = inst(p, "applyInstallPermission", arrayOf(Boolean::class.javaPrimitiveType, String::class.java), can, st)
    private fun resume(p: UpdatePage) = inst(p, "onPageResume", emptyArray())
    private fun tvs(v: View): List<TextView> = when (v) {
        is TextView -> listOf(v)
        is ViewGroup -> (0 until v.childCount).flatMap { tvs(v.getChildAt(it)) }
        else -> emptyList()
    }
    private fun btnText(p: UpdatePage): String = tvs(p).first { it.contentDescription == it.text.toString() && it.text.toString() in setOf("下载", "取消下载", "安装", "去设置", "检查更新", "重试") }.text.toString()
    private fun store(): DataStore {
        ds?.let { return it }
        val latch = CountDownLatch(1)
        val s = DataStore(appCtx) { latch.countDown() }
        s.dataBootstrap("""{"ledger":[],"portfolio":[],"prefs":{}}""")
        assertTrue(latch.await(15, TimeUnit.SECONDS)); assertTrue(s.isReady); ds = s; return s
    }
    private fun deps(st: String = """{"state":"idle"}""", check: () -> String = { "__ERR__noupdater" }) =
        SidebarDeps(store(), "0.41.3", 46, updateCheck = check, updateState = { st })
    private fun hint() = JSONObject().put("code", 47).put("name", "0.41.4").put("json", good()).put("at", System.currentTimeMillis())
    private fun good(code: Int = 47, name: String = "0.41.4") = JSONObject().put("versionCode", code).put("versionName", name).put("sha256", sha).put("oss", JSONObject().put("url", "https://example.com/a.apk")).toString()
    private fun pumpUntil(ms: Long = 4000, cond: () -> Boolean): Boolean {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end && !cond()) { shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(20) }
        shadowOf(Looper.getMainLooper()).idle(); return cond()
    }
    @Test fun parseStrictGoodAndBad() {
        assertEquals("https://example.com/a.apk", csParse(good())!!.optString("url"))
        val git = JSONObject(good()).put("oss", JSONObject()).put("github", JSONObject().put("url", " https://gh/x.apk ")).toString()
        assertEquals("https://gh/x.apk", csParse(git)!!.optString("url"))
        fun m(k: String, v: Any?) = JSONObject(good()).put(k, v).toString()
        val noVc = JSONObject(good()).apply { remove("versionCode") }.toString()
        val noUrl = JSONObject(good()).put("oss", JSONObject()).toString()
        val bad = listOf(null, "__ERR__offline", "", "not json", "[]", "{}", noVc, noUrl, m("versionCode", 0), m("versionCode", -1),
            m("versionCode", "47"), m("versionCode", 46.5), m("versionCode", true), m("versionCode", 3e9), m("versionCode", JSONObject.NULL),
            m("versionName", "  "), m("sha256", "a".repeat(63)), m("sha256", "g".repeat(64)), JSONObject(good()).put("oss", JSONObject()).put("github", JSONObject()).toString())
        for (b in bad) { assertNull("bad should fail: $b", csParse(b)); assertFalse(csShould(b, 46, 0, 0, 0L, 1L)) }
    }
    @Test fun shouldPromptTruthTable() {
        val now = 1000000L; val day = 24L * 60 * 60 * 1000
        assertTrue(csShould(good(47), 46, 0, 0, 0L, now))
        assertFalse(csShould(good(46), 46, 0, 0, 0L, now)); assertFalse(csShould(good(45), 46, 0, 0, 0L, now))
        assertFalse(csShould(good(47), 46, 47, 0, 0L, now)); assertTrue(csShould(good(47), 46, 46, 0, 0L, now))
        assertFalse(csShould(good(47), 46, 0, 47, now, now + day - 1)); assertTrue(csShould(good(47), 46, 0, 47, now, now + day))
        assertFalse(csShould(good(47), 46, 0, 47, now + 100, now)); assertTrue(csShould(good(48), 46, 0, 47, now, now + 10))
    }
    @Test fun prefReadWriteAndIgnoreNull() {
        assertNull(csRead("missing", null)); assertNull(csRead("missing"))
        assertTrue(csWrite("updateIgnored", JSONObject().put("code", 47).put("name", "0.41.4")))
        assertEquals(47, csRead("updateIgnored")!!.optInt("code"))
        assertFalse(csShould(good(47), 46, csRead("updateIgnored")!!.optInt("code"), 0, 0L, 1L))
        assertTrue(csWrite("updateIgnored", JSONObject.NULL)); assertNull(csRead("updateIgnored"))
    }
    @Test fun isBusyTruthTable() {
        val t = Array(6) { Boolean::class.javaPrimitiveType!! }
        assertFalse(cs("isBusy", t, false, false, false, false, false, false) as Boolean)
        for (i in 0 until 6) {
            val a = arrayOf<Any>(false, false, false, false, false, false); a[i] = true
            assertTrue("index $i busy", cs("isBusy", t, *a) as Boolean)
        }
    }
    @Test fun seedAvailableOpensAvailableWithoutAutoDownload() {
        var dl = 0; var ins = 0
        val d = SidebarDeps(store(), "0.41.3", 46, updateDownload = { dl++; "ok" }, updateInstall = { ins++; "ok" })
        val p = UpdatePage(appCtx, d)
        assertTrue(seed(p, good()))
        assertTrue(tvs(p).any { it.text == "有新版本 v0.41.4" })
        val btn = tvs(p).first { it.text == "下载" && it.contentDescription == "下载" }
        assertEquals(0, dl); assertEquals(0, ins)
        btn.performClick(); assertEquals(1, dl); assertEquals(0, ins)
        assertFalse(seed(UpdatePage(appCtx, d), good(45)))
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val sb = Sidebar(act, d); act.setContentView(sb); shadowOf(Looper.getMainLooper()).idle()
        assertTrue(inst(sb, "openUpdateFromColdStart", arrayOf(String::class.java), good()) as Boolean)
        assertTrue(sb.isPageOpen()); assertEquals(47, csRead("updatePrompt")!!.optInt("code")); assertEquals(0, ins)
        val pReady = UpdatePage(appCtx, deps(readyRaw)); perm(pReady, true, readyRaw)
        assertFalse(seed(pReady, good()))
        assertTrue(csWrite("updateHint", hint()))
        UpdatePage(appCtx, deps("""{"state":"downloading"}""")).apply { attach() }
        assertNotNull(csRead("updateHint"))
        csWrite("updateHint", JSONObject.NULL)
        assertTrue(csWrite("updateIgnored", JSONObject().put("code", 47)))
        assertFalse(seed(UpdatePage(appCtx, d), good()))
    }
    @Test fun hintShownInSettingsAndConsumedByUpdatePage() {
        assertTrue(csWrite("updateHint", hint()))
        val sp = SettingsPage(appCtx, deps()).apply { attach() }
        assertNotNull(tvs(sp).firstOrNull { it.tag == "settings-update-value" && it.text == "有新版本 v0.41.4" })
        val spDl = SettingsPage(appCtx, deps("""{"state":"downloading"}""")).apply { attach() }
        assertNotNull(tvs(spDl).firstOrNull { it.tag == "settings-update-value" && it.text == "下载中" })
        val up = UpdatePage(appCtx, deps()).apply { attach() }
        assertTrue(tvs(up).any { it.text == "有新版本 v0.41.4" } && tvs(up).any { it.text == "下载" })
        assertNull(csRead("updateHint"))
        assertTrue(csWrite("updateHint", hint())); assertTrue(csWrite("updateIgnored", JSONObject().put("code", 47)))
        val up2 = UpdatePage(appCtx, deps()).apply { attach() }
        assertNull(csRead("updateHint")); assertFalse(tvs(up2).any { it.text == "下载" })
    }
    @Test fun permissionRefreshBothDirections() {
        val p = UpdatePage(appCtx, deps())
        perm(p, false, readyRaw); assertEquals("去设置", btnText(p))
        perm(p, true, readyRaw); assertEquals("安装", btnText(p))
        perm(p, false, readyRaw); assertEquals("去设置", btnText(p))
        val pd = UpdatePage(appCtx, deps("""{"state":"downloading"}"""))
        perm(pd, true, """{"state":"downloading"}"""); assertEquals("取消下载", btnText(pd))
        perm(pd, false, """{"state":"downloading"}"""); assertEquals("取消下载", btnText(pd))
    }
    @Test fun permissionOnPageResumeApi34() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val p = UpdatePage(act, deps(readyRaw)); act.setContentView(p); p.attach()
        assertTrue(p.isAttachedToWindow); resume(p)
        val t = btnText(p); assertTrue(t in setOf("安装", "去设置"))
        val p2 = UpdatePage(act, deps()); perm(p2, act.packageManager.canRequestPackageInstalls(), readyRaw)
        assertEquals(btnText(p2), t)
    }
    @Test @Config(sdk = [25]) fun permissionOnPageResumeApi25() {
        val act = Robolectric.buildActivity(Activity::class.java).setup().get()
        val p = UpdatePage(act, deps(readyRaw)); act.setContentView(p); p.attach()
        resume(p); assertEquals("安装", btnText(p))
    }
    @Test fun processGateAndManualCheckUnchanged() {
        assertTrue(cs("tryAcquireProcess", emptyArray()) as Boolean)
        assertFalse(cs("tryAcquireProcess", emptyArray()) as Boolean)
        cs("resetForTest", emptyArray()); assertTrue(cs("tryAcquireProcess", emptyArray()) as Boolean)
        val sp = SettingsPage(appCtx, deps()).apply { attach() }
        assertNotNull(tvs(sp).firstOrNull { it.tag == "settings-update-value" && it.text == "检查更新" })
        var raw = "__ERR__offline"
        val p = UpdatePage(appCtx, deps(check = { raw })).apply { attach() }
        assertEquals("检查更新", btnText(p))
        tvs(p).first { it.text == "检查更新" }.performClick()
        assertTrue(pumpUntil { tvs(p).any { v -> v.text == "连不上更新服务器" } && btnText(p) == "重试" })
        assertTrue(csWrite("updateIgnored", JSONObject().put("code", 47))); raw = good()
        tvs(p).first { it.text == "重试" }.performClick()
        assertTrue(pumpUntil { tvs(p).any { v -> v.text == "恢复提醒" } && btnText(p) == "下载" })
    }
}
