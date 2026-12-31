package com.dd3boh.outertune.playback

/** 判断普通在线流是否明显短于目录预期时长；动态流与不可靠测量不判定为不完整。 */
internal object OnlinePlaybackCompleteness {
    fun isIncomplete(
        expectedDurationSeconds: Int,
        durationMs: Long,
        isFinal: Boolean = false,
        endPositionMs: Long = 0L,
        wasSeeked: Boolean = false,
        isDynamic: Boolean = false,
    ): Boolean {
        if (isDynamic || expectedDurationSeconds < MIN_EXPECTED_SECONDS) return false

        // 非正 duration（包括 Media3 C.TIME_UNSET）均视为总时长未知。
        val naturalEndMs = endPositionMs.takeIf { isFinal && !wasSeeked && it > 0L }
        val measuredDurationMs = if (durationMs > 0L) {
            // 容器也可能误报完整时长；未经拖动的自然 EOF 仍需核对实际终点。
            naturalEndMs?.let { minOf(durationMs, it) } ?: durationMs
        } else if (naturalEndMs != null) {
            naturalEndMs
        } else {
            return false
        }

        val expectedDurationMs = expectedDurationSeconds.toLong() * MILLIS_PER_SECOND
        if (measuredDurationMs >= expectedDurationMs) return false

        // 先保证实测小于预期，后续两个 Long 乘法均不会溢出。
        val missingDurationMs = expectedDurationMs - measuredDurationMs
        return missingDurationMs >= MIN_MISSING_MS &&
            measuredDurationMs * PERCENT_SCALE < expectedDurationMs * MAX_COMPLETE_PERCENT
    }

    private const val MIN_EXPECTED_SECONDS = 30
    private const val MIN_MISSING_MS = 20_000L
    private const val MILLIS_PER_SECOND = 1_000L
    private const val PERCENT_SCALE = 100L
    private const val MAX_COMPLETE_PERCENT = 80L
}
