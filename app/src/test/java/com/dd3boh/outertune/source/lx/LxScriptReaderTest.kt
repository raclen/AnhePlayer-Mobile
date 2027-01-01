package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream

class LxScriptReaderTest {
    private val maxBytes = LxScriptReader.MAX_SCRIPT_BYTES.toInt()

    private class ScriptStream(
        script: String,
        private val readError: Throwable? = null,
        private val closeError: Throwable? = null,
        private val chunkSize: Int = Int.MAX_VALUE,
        private var zeroFirst: Boolean = false,
    ) : ByteArrayInputStream(script.toByteArray(Charsets.UTF_8)) {
        var closed = false
            private set

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (zeroFirst) {
                zeroFirst = false
                return 0
            }
            // 先返回部分内容，模拟提供方在后续读取时失去授权或断开连接。
            if (available() == 0 && readError != null) throw readError
            return super.read(b, off, minOf(len, chunkSize))
        }

        override fun close() {
            closed = true
            closeError?.let { throw it }
        }
    }

    @Test
    fun `preserves utf8 and whitespace across split reads and closes stream`() {
        val script = "\n  // 音源脚本 🎵\r\nconst name = '中文'  \n"
        for (zeroFirst in listOf(false, true)) {
            val stream = ScriptStream(script, chunkSize = 1, zeroFirst = zeroFirst)
            assertEquals(LxScriptReadResult.Success(script), LxScriptReader.read { stream })
            assertTrue(stream.closed)
        }
    }

    @Test
    fun `distinguishes unavailable stream from empty script`() {
        assertEquals(LxScriptReadResult.Failure(LxScriptReadFailure.UNREADABLE), LxScriptReader.read { null })
        for (text in listOf("", "  \t\r\n", "\u3000")) {
            val stream = ScriptStream(text)
            assertEquals(LxScriptReadResult.Failure(LxScriptReadFailure.EMPTY), LxScriptReader.read { stream })
            assertTrue(stream.closed)
        }
    }

    @Test
    fun `permission denied on open read or close never returns a partial script`() {
        assertFailureAtEachStage(SecurityException("provider detail"), LxScriptReadFailure.PERMISSION)
    }

    @Test
    fun `provider errors are sanitized and not treated as permission failures`() {
        assertFailureAtEachStage(IOException("private path"), LxScriptReadFailure.UNREADABLE)
        assertFailureAtEachStage(IllegalStateException("provider detail"), LxScriptReadFailure.UNREADABLE)
    }

    private fun assertFailureAtEachStage(error: Exception, reason: LxScriptReadFailure) {
        val expected = LxScriptReadResult.Failure(reason)
        assertEquals(expected, LxScriptReader.read { throw error })
        for (stream in listOf(ScriptStream("partial", readError = error), ScriptStream("ok", closeError = error))) {
            val result = LxScriptReader.read { stream }
            assertEquals(expected, result)
            assertFalse(result.toString().contains(error.message!!))
            assertTrue(stream.closed)
        }
    }

    @Test
    fun `cancellation and fatal errors propagate without leaking streams`() {
        for (error in listOf(CancellationException(), AssertionError())) {
            assertSame(error, assertThrows(error.javaClass) { LxScriptReader.read { throw error } })
            for (stream in listOf(ScriptStream("partial", readError = error), ScriptStream("ok", closeError = error))) {
                assertSame(error, assertThrows(error.javaClass) { LxScriptReader.read { stream } })
                assertTrue(stream.closed)
            }
        }
    }

    @Test
    fun `limit counts utf8 bytes and allows exactly two MiB`() {
        assertEquals(2 * 1024 * 1024, maxBytes)
        val script = "a".repeat(maxBytes - 3) + "音"
        val exact = ScriptStream(script)
        assertEquals(LxScriptReadResult.Success(script), LxScriptReader.read { exact })
        assertTrue(exact.closed)
        val over = ScriptStream(script + "a")
        assertEquals(LxScriptReadResult.Failure(LxScriptReadFailure.TOO_LARGE), LxScriptReader.read { over })
        assertTrue(over.closed)
    }

    @Test
    fun `stops after one extra byte without draining a large file`() {
        val stream = object : InputStream() {
            var count = 0
            var closed = false
            override fun read(): Int {
                count++
                check(count <= maxBytes + 1)
                return 'a'.code
            }

            override fun read(b: ByteArray, off: Int, len: Int): Int {
                count += len
                check(count <= maxBytes + 1)
                return len
            }

            override fun close() { closed = true }
        }
        assertEquals(LxScriptReadResult.Failure(LxScriptReadFailure.TOO_LARGE), LxScriptReader.read { stream })
        assertEquals(maxBytes + 1, stream.count)
        assertTrue(stream.closed)
    }
}
