package com.dd3boh.outertune.utils

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLogManagerTest {
    @Test
    fun `recordNonFatal ignores cancellation exceptions and keeps regular errors`() {
        val marker = "non-fatal-marker-${System.nanoTime()}"
        // 正常取消应在调用 android.util.Log 与写入内存队列前直接返回。
        AppLogManager.recordNonFatal(CancellationException("cancel-$marker"))
        assertFalse(AppLogManager.getRuntimeLog().contains("cancel-$marker"))

        // 普通异常应继续进入记录路径（纯 JVM 环境中可能因 android.util.Log 未 mock 而抛出 RuntimeException）。
        val enteredLogPath = try {
            AppLogManager.recordNonFatal(IllegalStateException(marker))
            AppLogManager.getRuntimeLog().contains(marker)
        } catch (error: RuntimeException) {
            error.message?.contains("not mocked") == true
        }
        assertTrue(enteredLogPath)
    }
}
