package com.orangefish.lilcount

import com.orangefish.lilcount.agent.AgentServicesImpl
import com.orangefish.lilcount.agent.createForTest
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

/** 需要 AgentServices 的 S2 测试共用底座：一个到 v2 的空库 + 可覆盖的 embedder。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@SQLiteMode(SQLiteMode.Mode.NATIVE)
abstract class S2ServicesTestBase : S2TestBase() {

    internal lateinit var svc: AgentServicesImpl

    /** 子类可覆盖：注入假 embedder（不联外网）。 */
    protected open fun embedder(): (List<String>) -> List<FloatArray>? = { null }

    @Before
    fun bootServices() {
        appCtx = RuntimeEnvironment.getApplication()
        wipe()
        openStore(EMPTY)
        svc = createForTest(appCtx, ds, embedder())
    }

    @After
    fun stopServices() {
        closeStore()
        wipe()
    }

    protected fun assertError(prefix: String, actual: String) =
        assertTrue("期望 $prefix，实际: $actual", actual.startsWith(prefix))
}
