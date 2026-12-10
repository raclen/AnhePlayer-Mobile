package com.dd3boh.wma

import java.io.File
import java.io.IOException

/** 共用 WMA 组件返回的音频信息。 */
public data class WmaProbeInfo(
    public val durationMs: Long,
    public val sampleRate: Int,
    public val channels: Int,
    public val bitsPerSample: Int,
    public val codec: Int,
    public val title: String = "",
    public val artist: String = "",
    public val album: String = "",
)

/** 与 `anhe_wma.h` 的失败码一一对应，message 用于向用户说明失败原因。 */
public enum class WmaFailure(public val code: Int, public val message: String) {
    INVALID(WmaNative.INVALID, "文件损坏或不是有效的 WMA"),
    UNSUPPORTED(WmaNative.UNSUPPORTED, "不支持的 WMA 编码"),
    PROTECTED(WmaNative.PROTECTED, "受 DRM 保护的 WMA 无法播放"),
    IO(WmaNative.IO, "读取或写入 WMA 文件失败"),
    TOO_LARGE(WmaNative.TOO_LARGE, "转码后的音频超出缓存上限"),
    CANCELLED(WmaNative.CANCELLED, "WMA 转码已取消"),
    UNKNOWN(99, "WMA 转码失败"),
    ;

    public companion object {
        public fun of(code: Int): WmaFailure = entries.firstOrNull { it.code == code } ?: UNKNOWN
    }
}

public class WmaException(
    public val failure: WmaFailure,
    cause: Throwable? = null,
) : IOException(failure.message, cause)

/**
 * 供播放缓存注入的转码入口。
 *
 * 真实实现是 [JniWmaPreparer]；单元测试用假实现验证 LRU / single-flight / 取消。
 */
public interface WmaPreparer {
    /**
     * 把 WMA 解码为 16/24-bit PCM WAV。
     *
     * [output] 必须是尚不存在的 app 私有临时路径：共用 C 会独占创建，失败时清理。
     * 成功返回时文件已完整写入。
     */
    public fun prepareWav(
        input: File,
        output: File,
        maxBytes: Long,
        cancel: (() -> Boolean)? = null,
    ): WmaProbeInfo

    /** 只解析头信息，不产生输出文件。 */
    public fun probe(input: File): WmaProbeInfo
}

/** 基于共用 C 静态库的真实实现。 */
public object JniWmaPreparer : WmaPreparer {
    private const val STRING_SLOT = 512
    private const val STRING_COUNT = 3

    override fun prepareWav(
        input: File,
        output: File,
        maxBytes: Long,
        cancel: (() -> Boolean)?,
    ): WmaProbeInfo {
        require(maxBytes > 0) { "maxBytes 必须为正数" }
        val numbers = LongArray(5)
        val strings = ByteArray(STRING_SLOT * STRING_COUNT)
        val signal = cancel?.let { check -> WmaCancelSignal { check() } }
        val code = WmaNative.nativePrepare(
            input.absolutePath.toByteArray(Charsets.UTF_8),
            output.absolutePath.toByteArray(Charsets.UTF_8),
            WmaNative.KIND_WAV,
            maxBytes,
            signal,
            numbers,
            strings,
        )
        if (code != WmaNative.OK) throw WmaException(WmaFailure.of(code))
        return decode(numbers, strings)
    }

    override fun probe(input: File): WmaProbeInfo {
        val numbers = LongArray(5)
        val strings = ByteArray(STRING_SLOT * STRING_COUNT)
        val code = WmaNative.nativeProbe(input.absolutePath.toByteArray(Charsets.UTF_8), numbers, strings)
        if (code != WmaNative.OK) throw WmaException(WmaFailure.of(code))
        return decode(numbers, strings)
    }

    private fun decode(numbers: LongArray, strings: ByteArray): WmaProbeInfo = WmaProbeInfo(
        durationMs = numbers[0],
        sampleRate = numbers[1].toInt(),
        channels = numbers[2].toInt(),
        bitsPerSample = numbers[3].toInt(),
        codec = numbers[4].toInt(),
        title = readSlot(strings, 0),
        artist = readSlot(strings, 1),
        album = readSlot(strings, 2),
    )

    private fun readSlot(bytes: ByteArray, slot: Int): String {
        val start = slot * STRING_SLOT
        var end = start
        val limit = start + STRING_SLOT
        while (end < limit && bytes[end] != 0.toByte()) end++
        return String(bytes, start, end - start, Charsets.UTF_8)
    }
}
