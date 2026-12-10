package com.dd3boh.wma

/**
 * 共用 WMA C 组件的极薄 JNI 绑定。
 *
 * 路径一律以 UTF-8 字节传递（不是 JVM modified UTF-8），由 C 侧补 NUL。
 * 失败码与 `native/wma/include/anhe_wma.h` 完全一致。
 */
public object WmaNative {
    public const val OK: Int = 0
    public const val INVALID: Int = 1
    public const val UNSUPPORTED: Int = 2
    public const val PROTECTED: Int = 3
    public const val IO: Int = 4
    public const val TOO_LARGE: Int = 5
    public const val CANCELLED: Int = 6

    public const val KIND_FLAC: Int = 1
    public const val KIND_WAV: Int = 2

    init {
        System.loadLibrary("anhe_wma_jni")
    }

    /**
     * @param numbers 长度至少 5，依次写入 durationMs / sampleRate / channels / bitsPerSample / codec
     * @param strings 长度至少 1536，写入 title / artist / album 三个 512 字节 UTF-8 槽
     * @return 共用 C 的返回码
     */
    public external fun nativeProbe(path: ByteArray, numbers: LongArray, strings: ByteArray): Int

    /**
     * [output] 必须是尚不存在的文件；共用 C 会独占创建，失败时自行清理。
     */
    public external fun nativePrepare(
        input: ByteArray,
        output: ByteArray,
        kind: Int,
        maxBytes: Long,
        cancel: WmaCancelSignal?,
        numbers: LongArray,
        strings: ByteArray,
    ): Int
}

/** C 侧通过 `shouldCancel()Z` 轮询取消，必须保持该 JVM 方法签名。 */
public fun interface WmaCancelSignal {
    public fun shouldCancel(): Boolean
}
