package com.dd3boh.outertune.source.account

/** 顶层登录框和官方扫码框都在显示二维码时，才短暂允许截图。 */
internal class MusicWebQrCaptureState {
    private var containerVisibleAt: Long? = null
    private var frameVisibleAt: Long? = null

    fun report(mainFrame: Boolean, visible: Boolean, now: Long) {
        val time = now.takeIf { visible }
        if (mainFrame) containerVisibleAt = time else frameVisibleAt = time
    }

    fun isAllowed(now: Long): Boolean = isRecent(containerVisibleAt, now) && isRecent(frameVisibleAt, now)

    fun reset() {
        containerVisibleAt = null
        frameVisibleAt = null
    }

    private fun isRecent(visibleAt: Long?, now: Long): Boolean =
        visibleAt != null && (now - visibleAt) in 0 until 1_250L
}
