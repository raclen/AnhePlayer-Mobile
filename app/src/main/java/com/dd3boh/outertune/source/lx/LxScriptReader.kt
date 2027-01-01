package com.dd3boh.outertune.source.lx

import kotlinx.coroutines.CancellationException
import java.io.ByteArrayOutputStream
import java.io.InputStream

/**
 * 读取本地洛雪音源脚本的纯 Kotlin 逻辑：有界读取 UTF-8 字节，并把打开、读取和关闭阶段的异常安全归类。
 *
 * 非 suspend，调用方需自行切到 IO 线程；结果不携带原始异常消息，取消异常与 [Error] 继续向上抛出。
 */
internal object LxScriptReader {
    // 与 LxSourceInstaller 的在线脚本导入上限（2 MiB）保持一致，避免本地读取绕过同一脚本大小约束。
    const val MAX_SCRIPT_BYTES = 2L * 1024 * 1024

    fun read(openStream: () -> InputStream?): LxScriptReadResult {
        return try {
            openStream()?.use { readStream(it) }
                ?: LxScriptReadResult.Failure(LxScriptReadFailure.UNREADABLE)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: SecurityException) {
            LxScriptReadResult.Failure(LxScriptReadFailure.PERMISSION)
        } catch (_: Exception) {
            LxScriptReadResult.Failure(LxScriptReadFailure.UNREADABLE)
        }
    }

    private fun readStream(input: InputStream): LxScriptReadResult {
        val bytes = readBytesBounded(input)
            ?: return LxScriptReadResult.Failure(LxScriptReadFailure.TOO_LARGE)
        val script = String(bytes, Charsets.UTF_8)
        return if (script.isBlank()) {
            LxScriptReadResult.Failure(LxScriptReadFailure.EMPTY)
        } else {
            LxScriptReadResult.Success(script)
        }
    }

    /** 只多读一个字节区分恰好达到上限和超限，不依赖文件提供方声明的长度。 */
    private fun readBytesBounded(input: InputStream): ByteArray? {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        val output = ByteArrayOutputStream(buffer.size)
        while (output.size() < MAX_SCRIPT_BYTES) {
            val remaining = MAX_SCRIPT_BYTES.toInt() - output.size()
            val count = input.read(buffer, 0, minOf(buffer.size, remaining))
            if (count < 0) return output.toByteArray()
            if (count == 0) {
                // 极少数 InputStream 实现可能返回 0，退化为单字节读取避免空转。
                val single = input.read()
                if (single < 0) return output.toByteArray()
                output.write(single)
            } else {
                output.write(buffer, 0, count)
            }
        }
        return if (input.read() == -1) output.toByteArray() else null
    }
}

internal sealed interface LxScriptReadResult {
    data class Success(val script: String) : LxScriptReadResult
    data class Failure(val reason: LxScriptReadFailure) : LxScriptReadResult
}

internal enum class LxScriptReadFailure {
    PERMISSION,
    UNREADABLE,
    EMPTY,
    TOO_LARGE,
}
