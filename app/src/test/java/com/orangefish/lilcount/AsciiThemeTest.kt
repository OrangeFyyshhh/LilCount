package com.orangefish.lilcount

import android.content.Context
import com.orangefish.lilcount.ui.DEFAULT_THEME
import com.orangefish.lilcount.ui.LedgerPaper
import com.orangefish.lilcount.ui.THEME_AMBER
import com.orangefish.lilcount.ui.THEME_BLUE
import com.orangefish.lilcount.ui.T
import com.orangefish.lilcount.ui.asciiBar
import com.orangefish.lilcount.ui.catSlotColorRes
import com.orangefish.lilcount.ui.migrateTheme
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class AsciiThemeTest : S2ServicesTestBase() {

    @Test
    fun asciiBarEdgesAndClamp() {
        val cells = T.deco.progressCells
        assertEquals(T.deco.barEmpty.repeat(cells), asciiBar(0f))
        assertEquals(T.deco.barFull.repeat(5) + T.deco.barEmpty.repeat(5), asciiBar(0.5f))
        assertEquals(T.deco.barFull.repeat(cells), asciiBar(1f))
        assertEquals(T.deco.barFull.repeat(cells), asciiBar(1.7f))
        assertEquals(T.deco.barEmpty.repeat(cells), asciiBar(-0.4f))
        assertEquals(T.deco.barFull.repeat(2) + T.deco.barEmpty.repeat(2), asciiBar(0.5f, 4))
        assertEquals("", asciiBar(0.5f, 0))
    }

    @Test
    fun categorySlotMapsToCatTokens() {
        assertEquals(R.color.t_cat1, catSlotColorRes(0))
        assertEquals(R.color.t_cat2, catSlotColorRes(1))
        assertEquals(R.color.t_cat3, catSlotColorRes(2))
        assertEquals(R.color.t_cat4, catSlotColorRes(3))
        assertEquals(R.color.t_cat5, catSlotColorRes(4))
        assertEquals(R.color.t_ink3, catSlotColorRes(5))
        assertEquals(R.color.t_ink3, catSlotColorRes(-1))
        val p = LedgerPaper.of(appCtx)
        assertEquals(appCtx.getColor(R.color.t_cat1), LedgerPaper.slotColor(p, 0))
        assertEquals(appCtx.getColor(R.color.t_cat5), LedgerPaper.slotColor(p, 4))
        assertEquals(appCtx.getColor(R.color.t_ink3), LedgerPaper.slotColor(p, 9))
        assertEquals(appCtx.getColor(R.color.t_cat2), LedgerPaper.catColor(p, "交通"))
        assertEquals(appCtx.getColor(R.color.t_ink3), LedgerPaper.catColor(p, "其他"))
    }

    @Test
    fun legacyThemeMigrationWritesOnceAndIsIdempotent() {
        val ui = appCtx.getSharedPreferences("lilcount.ui", Context.MODE_PRIVATE)
        ui.edit().putString("scheme", "dark").commit()
        assertEquals("ok", ds.dataApply(JSONObject().put("op", "prefs.set")
            .put("prefs", JSONObject().put("scheme", "dark")).toString()))
        val snap = JSONObject(ds.snapshot())
        assertEquals("dark", snap.getJSONObject("prefs").getString("scheme"))
        var writes = 0
        val migrate = { writeToUi: Boolean ->
            migrateTheme(ui.getString("scheme", DEFAULT_THEME)) { value ->
                writes++
                if (writeToUi) ui.edit().putString("scheme", value).commit()
                assertEquals("ok", ds.dataApply(JSONObject().put("op", "prefs.set")
                    .put("prefs", JSONObject().put("scheme", value)).toString()))
            }
        }
        assertEquals(THEME_BLUE, migrate(true))
        assertEquals(1, writes)
        assertEquals(THEME_BLUE, ui.getString("scheme", ""))
        assertEquals(THEME_BLUE, JSONObject(ds.snapshot()).getJSONObject("prefs").getString("scheme"))
        assertEquals(THEME_BLUE, migrate(true))
        assertEquals(1, writes)
        ui.edit().putString("scheme", THEME_AMBER).commit()
        assertEquals(THEME_AMBER, migrate(true))
        assertEquals(1, writes)
        for (raw in listOf("light", "auto", "", "weird")) {
            var w = 0
            assertEquals(THEME_BLUE, migrateTheme(raw) { w++ })
            assertEquals(1, w)
            assertEquals(THEME_BLUE, migrateTheme("blue") { w++ })
            assertEquals(1, w)
        }
        assertEquals(THEME_AMBER, ui.getString("scheme", ""))
    }
}
