package com.dd3boh.outertune.source.account

/** 本次网页内存中的候选去重与重试预算；旧会话仍由 key 基线单独排除。 */
internal class MusicWebVerificationAttempts {
    private val attempts = mutableMapOf<String, Int>()
    private var total = 0
    private var observedHeader: String? = null
    private var observedAt = 0L

    fun reset() {
        attempts.clear()
        total = 0
        observedHeader = null
        observedAt = 0L
    }

    fun canRetry(candidates: List<MusicWebCookie>): Boolean = next(candidates) != null

    fun take(candidates: List<MusicWebCookie>, now: Long, manual: Boolean): MusicWebCookie? {
        val candidate = next(candidates)
        val header = candidate?.header
        if (header != observedHeader) {
            observedHeader = header
            observedAt = now
        }
        if (candidate == null || (!manual && now - observedAt < 600)) return null
        // 同一个 key 的 UID、登录方式或别名变动后是新候选；不被上次失败锁死。
        attempts[candidate.header] = attempts.getOrDefault(candidate.header, 0) + 1
        total++
        return candidate
    }

    private fun next(candidates: List<MusicWebCookie>): MusicWebCookie? = if (total >= 6) {
        null
    } else {
        candidates.minByOrNull { attempts.getOrDefault(it.header, 0) }
            ?.takeIf { attempts.getOrDefault(it.header, 0) < 2 }
    }
}

internal class MusicWebVerificationSnapshot(
    private val selected: MusicWebCookie,
    available: List<MusicWebCookie>,
) {
    private val knownAccounts = available.map { it.sourceUrl to it.accountIdentity }.toSet()

    fun isCurrent(available: Sequence<MusicWebCookie>): Boolean {
        var selectedUnchanged = false
        for (cookie in available) {
            if (cookie.sourceUrl == selected.sourceUrl && cookie.header == selected.header) selectedUnchanged = true
            // 其他地址同一账号补写 Cookie 无须重验；发现不同账号则等新一轮核对。
            if (cookie.accountIdentity != selected.accountIdentity && (cookie.sourceUrl to cookie.accountIdentity) !in knownAccounts) {
                return false
            }
        }
        return selectedUnchanged
    }
}
