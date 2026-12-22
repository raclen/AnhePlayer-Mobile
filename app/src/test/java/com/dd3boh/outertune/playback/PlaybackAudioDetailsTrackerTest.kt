package com.dd3boh.outertune.playback

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackAudioDetailsTrackerTest {
    private data class Window(val uid: Int, val mediaId: String = "song")

    @Test
    fun `格式与资源大小无论先后均可合并`() {
        val window = Window(1)
        val tracker = PlaybackAudioDetailsTracker<Window>()
        tracker.begin(window, window.mediaId)
        tracker.size(window, 1024)
        tracker.format(window, AudioStreamDetails(mimeType = "audio/flac", sampleRate = 48000))
        assertEquals(1024L, tracker.state.value?.details?.sizeBytes)
        assertEquals(48000, tracker.state.value?.details?.sampleRate)
        tracker.size(window, 2048)
        assertEquals("audio/flac", tracker.state.value?.details?.mimeType)
        assertEquals(2048L, tracker.state.value?.details?.sizeBytes)
    }

    @Test
    fun `同一歌曲的新窗口清空旧格式并拒绝迟到事件`() {
        val first = Window(1)
        val second = Window(2)
        val tracker = PlaybackAudioDetailsTracker<Window>()
        tracker.begin(first, first.mediaId)
        tracker.format(first, AudioStreamDetails(mimeType = "audio/mpeg", bitrate = 128000))
        tracker.size(first, 1024)
        tracker.begin(second, second.mediaId)
        tracker.format(first, AudioStreamDetails(mimeType = "audio/flac"))
        tracker.size(first, 2048)
        assertEquals(AudioStreamDetails(), tracker.state.value?.details)
        tracker.format(second, AudioStreamDetails(mimeType = "audio/opus"))
        assertEquals("audio/opus", tracker.state.value?.details?.mimeType)
    }

    @Test
    fun `自动换源的新格式不能继承旧音频字段与未知大小`() {
        val window = Window(1)
        val tracker = PlaybackAudioDetailsTracker<Window>()
        tracker.begin(window, window.mediaId)
        tracker.format(window, AudioStreamDetails(mimeType = "audio/flac", bitsPerSample = 24, sampleRate = 96000))
        tracker.size(window, 1024)
        tracker.size(window, null)
        tracker.format(window, AudioStreamDetails(mimeType = "audio/mpeg", bitrate = 128000))
        assertNull(tracker.state.value?.details?.bitsPerSample)
        assertNull(tracker.state.value?.details?.sampleRate)
        assertNull(tracker.state.value?.details?.sizeBytes)
    }

    @Test
    fun `当前窗口刷新不重置信息而停播清理后不接受旧事件`() {
        val window = Window(1)
        val tracker = PlaybackAudioDetailsTracker<Window>()
        tracker.begin(window, window.mediaId)
        tracker.format(window, AudioStreamDetails(bitrate = 320000))
        tracker.begin(window, window.mediaId)
        assertEquals(320000, tracker.state.value?.details?.bitrate)
        tracker.clear()
        tracker.size(window, 1024)
        tracker.format(window, AudioStreamDetails(bitrate = 128000))
        assertNull(tracker.state.value)
    }
}
