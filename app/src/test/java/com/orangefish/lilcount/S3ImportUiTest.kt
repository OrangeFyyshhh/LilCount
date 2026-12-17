package com.orangefish.lilcount

import android.os.Handler
import android.os.Looper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * S3 W6：导入收尾的 UI 刷新必须回主线程。
 * 回归场景：`lilcount-book-import` 线程直接 `sidebar.onContentChanged()` →
 * `CalledFromWrongThreadException`（BookshelfPage.paintList）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class S3ImportUiTest {

    @Test
    fun importRefreshIsPostedToMainThreadAndNeverRunsOnImportThread() {
        val main = Handler(Looper.getMainLooper())
        var ranOn: Thread? = null
        val ui = MainActivity.ImportUi(main)
        val importer = Thread { ui.afterImport(Runnable { ranOn = Thread.currentThread() }) }
        importer.start()
        importer.join()
        // 导入线程上不许直接刷新书架：直接跑会在这里拿到 importer 线程
        assertNull("书架刷新不得在导入线程上直接执行", ranOn)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(Looper.getMainLooper().thread, ranOn)
    }
}
