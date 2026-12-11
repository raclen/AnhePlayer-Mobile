package com.dd3boh.outertune.source.account

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 只验证与 Android UI 无关的截图授权策略。 */
class MusicWebQrCaptureStateTest {
    @Test
    fun requiresBothTheOfficialDialogAndTheWaitingQrFrame() {
        val state = MusicWebQrCaptureState()
        assertFalse(state.isAllowed(100))
        state.report(mainFrame = true, visible = true, now = 100)
        assertFalse(state.isAllowed(100))
        state.report(mainFrame = false, visible = true, now = 110)
        assertTrue(state.isAllowed(110))
    }

    @Test
    fun eitherFrameHidingRevokesCaptureIncludingAfterUserScans() {
        val state = MusicWebQrCaptureState()
        state.report(mainFrame = true, visible = true, now = 100)
        state.report(mainFrame = false, visible = true, now = 110)
        state.report(mainFrame = false, visible = false, now = 120)
        assertFalse(state.isAllowed(120))
        state.report(mainFrame = false, visible = true, now = 130)
        assertTrue(state.isAllowed(130))
        state.report(mainFrame = true, visible = false, now = 140)
        assertFalse(state.isAllowed(140))
    }

    @Test
    fun aMissingRenewalOrNavigationCannotReuseAnOldQrState() {
        val state = MusicWebQrCaptureState()
        state.report(mainFrame = true, visible = true, now = 100)
        state.report(mainFrame = false, visible = true, now = 100)
        assertTrue(state.isAllowed(1_349))
        state.report(mainFrame = true, visible = true, now = 1_349)
        assertFalse(state.isAllowed(1_350))
        state.report(mainFrame = false, visible = true, now = 1_351)
        assertTrue(state.isAllowed(1_351))
        state.reset()
        state.report(mainFrame = true, visible = true, now = 1_352)
        assertFalse(state.isAllowed(1_352))
    }
}
