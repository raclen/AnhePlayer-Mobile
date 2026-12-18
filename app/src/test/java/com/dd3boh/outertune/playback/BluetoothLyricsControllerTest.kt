package com.dd3boh.outertune.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata as Media3Metadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.dd3boh.outertune.db.entities.LyricsEntity.Companion.uninitializedLyric
import com.dd3boh.outertune.models.MediaMetadata as AppMediaMetadata
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.akanework.gramophone.logic.utils.SemanticLyrics
import org.akanework.gramophone.logic.utils.SemanticLyrics.LyricLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger

class BluetoothLyricsControllerTest {

    private class FakePlayerState(
        initialPlaying: Boolean = true,
        initialPositionMs: Long = 0L,
        initialSpeed: Float = 1f,
    ) {
        var isPlaying: Boolean = initialPlaying
        var positionMs: Long = initialPositionMs
        var playbackParameters: PlaybackParameters = PlaybackParameters(initialSpeed)
        var currentMediaItem: MediaItem? = null
        var currentAppMetadata: AppMediaMetadata? = null
        var mediaMetadata: Media3Metadata = Media3Metadata.EMPTY
        val listeners = CopyOnWriteArrayList<Player.Listener>()

        val proxy: Player = Proxy.newProxyInstance(
            Player::class.java.classLoader,
            arrayOf(Player::class.java),
        ) { _, method, args ->
            when (method.name) {
                "addListener" -> {
                    (args?.get(0) as? Player.Listener)?.let { listeners.addIfAbsent(it) }
                    Unit
                }
                "removeListener" -> {
                    (args?.get(0) as? Player.Listener)?.let { listeners.remove(it) }
                    Unit
                }
                "isPlaying", "getIsPlaying" -> isPlaying
                "getCurrentPosition" -> positionMs
                "getPlaybackParameters" -> playbackParameters
                "getCurrentMediaItem" -> currentMediaItem
                "getMediaMetadata" -> mediaMetadata
                "getPlaybackState" -> Player.STATE_READY
                "getPlayWhenReady" -> isPlaying
                "toString" -> "FakePlayerState"
                "hashCode" -> System.identityHashCode(this)
                "equals" -> false
                else -> defaultReturn(method.returnType)
            }
        } as Player

        fun setTrack(
            id: String,
            title: String,
            artist: String,
            album: String? = "原专辑",
        ) {
            val appMeta = AppMediaMetadata(
                id = id,
                title = title,
                artists = listOf(AppMediaMetadata.Artist(id = null, name = artist)),
                duration = 240,
                genre = null,
            )
            val m3Meta = Media3Metadata.Builder()
                .setTitle(title)
                .setDisplayTitle(title)
                .setArtist(artist)
                .setSubtitle(artist)
                .setAlbumTitle(album)
                .setMediaType(Media3Metadata.MEDIA_TYPE_MUSIC)
                .build()
            val item = MediaItem.Builder()
                .setMediaId(id)
                .setTag(appMeta)
                .setMediaMetadata(m3Meta)
                .build()
            currentMediaItem = item
            currentAppMetadata = appMeta
            mediaMetadata = m3Meta
            listeners.forEach { it.onMediaItemTransition(item, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) }
            listeners.forEach { it.onMediaMetadataChanged(m3Meta) }
        }

        fun updatePlaying(playing: Boolean) {
            if (isPlaying == playing) return
            isPlaying = playing
            listeners.forEach { it.onIsPlayingChanged(playing) }
        }

        fun seekToPosition(newPositionMs: Long) {
            val oldPos = Player.PositionInfo(
                null, 0, currentMediaItem, null, 0, positionMs, positionMs, -1, -1
            )
            positionMs = newPositionMs
            val newPos = Player.PositionInfo(
                null, 0, currentMediaItem, null, 0, newPositionMs, newPositionMs, -1, -1
            )
            listeners.forEach {
                it.onPositionDiscontinuity(oldPos, newPos, Player.DISCONTINUITY_REASON_SEEK)
            }
        }

        private fun defaultReturn(type: Class<*>): Any? = when (type) {
            java.lang.Boolean.TYPE -> false
            java.lang.Integer.TYPE -> 0
            java.lang.Long.TYPE -> 0L
            java.lang.Float.TYPE -> 0f
            java.lang.Double.TYPE -> 0.0
            else -> null
        }
    }

    private fun syncedLyrics(vararg lines: LyricLine): SemanticLyrics.SyncedLyrics =
        SemanticLyrics.SyncedLyrics(lines.toList())

    private fun line(
        startMs: Int,
        text: String,
        translated: Boolean = false,
        endMs: Int = startMs + 2_000,
    ): LyricLine = LyricLine(
        text = text,
        start = startMs.toULong(),
        end = endMs.toULong(),
        words = null,
        speaker = null,
        isTranslated = translated,
    )

    @Test
    fun timeline_ignoresUnsyncedAndUninitializedLyrics() {
        assertTrue(BluetoothLyricsTimeline.from(null).isEmpty)
        assertTrue(BluetoothLyricsTimeline.from(uninitializedLyric).isEmpty)
        assertTrue(
            BluetoothLyricsTimeline.from(
                SemanticLyrics.UnsyncedLyrics(listOf("第一句" to null))
            ).isEmpty
        )
    }

    @Test
    fun timeline_mergesCharacterLevelLinesAndHandlesTranslation() {
        val lyrics = syncedLyrics(
            line(1_000, "晚"),
            line(1_200, "风"),
            line(1_400, "轻"),
            line(1_600, "吹"),
            line(4_500, "Hello\nWorld"),
            line(4_500, "你好  世界", translated = true),
            line(9_000, "Same"),
            line(9_000, "same", translated = true),
        )

        val timeline = BluetoothLyricsTimeline.from(lyrics)
        assertEquals(3, timeline.entries.size)
        assertEquals(1_000L, timeline.entries[0].startMs)
        assertEquals("晚风轻吹", timeline.entries[0].mainText)

        assertEquals(-1, timeline.findActiveIndex(500L, lookaheadMs = 0L))
        assertEquals(0, timeline.findActiveIndex(1_000L, lookaheadMs = 0L))
        assertEquals(1, timeline.findActiveIndex(5_000L, lookaheadMs = 0L))
        assertEquals("Hello World", timeline.formatLine(1, includeTranslation = false))
        assertEquals("Hello World / 你好 世界", timeline.formatLine(1, includeTranslation = true))
        // 译文与原文相同时不重复拼接
        assertEquals("Same", timeline.formatLine(2, includeTranslation = true))
        assertEquals(4_500L, timeline.nextTransitionMs(0))
        assertNull(timeline.nextTransitionMs(2))
    }

    @Test
    fun formatter_appliesTitleAndArtistModesWithoutDroppingAlbumOrMediaType() {
        val base = Media3Metadata.Builder()
            .setTitle("晴天")
            .setDisplayTitle("晴天")
            .setArtist("周杰伦")
            .setSubtitle("周杰伦")
            .setAlbumTitle("叶惠美")
            .setMediaType(Media3Metadata.MEDIA_TYPE_MUSIC)
            .build()

        val titleMode = BluetoothLyricsFormatter.apply(base, "故事的小黄花", BluetoothLyricsMode.TITLE)
        assertEquals("故事的小黄花", titleMode.title?.toString())
        assertEquals("故事的小黄花", titleMode.displayTitle?.toString())
        assertEquals("晴天 - 周杰伦", titleMode.artist?.toString())
        assertEquals("晴天 - 周杰伦", titleMode.subtitle?.toString())
        assertEquals("叶惠美", titleMode.albumTitle?.toString())
        assertEquals(Media3Metadata.MEDIA_TYPE_MUSIC, titleMode.mediaType)

        val artistMode = BluetoothLyricsFormatter.apply(base, "故事的小黄花", BluetoothLyricsMode.ARTIST)
        assertEquals("晴天", artistMode.title?.toString())
        assertEquals("晴天", artistMode.displayTitle?.toString())
        assertEquals("故事的小黄花", artistMode.artist?.toString())
        assertEquals("故事的小黄花", artistMode.subtitle?.toString())
        assertEquals("周杰伦", artistMode.albumTitle?.toString())

        val blank = BluetoothLyricsFormatter.apply(base, "   \n ", BluetoothLyricsMode.TITLE)
        assertEquals(base, blank)
    }

    @Test
    fun controller_respectsBluetoothConnectionAndRestoresOriginalMetadata() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val playerState = FakePlayerState(initialPlaying = true, initialPositionMs = 2_000L)
        playerState.setTrack(id = "song-1", title = "夜曲", artist = "周杰伦")
        val loadCount = AtomicInteger(0)

        val emittedTitles = CopyOnWriteArrayList<String?>()
        val controller = BluetoothLyricsController(
            delegatePlayer = playerState.proxy,
            scope = scope,
            lyricsLoader = {
                loadCount.incrementAndGet()
                syncedLyrics(
                    line(1_000, "一群嗜血的蚂蚁"),
                    line(5_000, "被腐肉所吸引"),
                )
            },
            metadataResolver = { playerState.currentAppMetadata },
            initialConfig = BluetoothLyricsConfig(
                enabled = true,
                mode = BluetoothLyricsMode.TITLE,
                onlyWhenBluetoothConnected = true,
            ),
            initialBluetoothConnected = false,
            ioDispatcher = Dispatchers.Unconfined,
            lookaheadMs = 0L,
        )

        controller.sessionPlayer.addListener(object : Player.Listener {
            override fun onMediaMetadataChanged(mediaMetadata: Media3Metadata) {
                emittedTitles.add(mediaMetadata.title?.toString())
            }
        })

        // 未连接蓝牙：不应加载歌词，对外保持原歌名
        assertEquals(0, loadCount.get())
        assertEquals("夜曲", controller.sessionPlayer.mediaMetadata.title?.toString())

        // 连接蓝牙车机：立即加载并推送当前句，底层 player 仍保持原歌名
        controller.updateBluetoothConnected(true)
        assertEquals(1, loadCount.get())
        assertEquals("一群嗜血的蚂蚁", controller.sessionPlayer.mediaMetadata.title?.toString())
        assertEquals("夜曲 - 周杰伦", controller.sessionPlayer.mediaMetadata.artist?.toString())
        assertEquals("夜曲", playerState.mediaMetadata.title?.toString())
        assertEquals("一群嗜血的蚂蚁", emittedTitles.lastOrNull())

        // 暂停播放：恢复原歌名
        playerState.updatePlaying(false)
        assertEquals("夜曲", controller.sessionPlayer.mediaMetadata.title?.toString())
        assertEquals("周杰伦", controller.sessionPlayer.mediaMetadata.artist?.toString())

        // 恢复播放并拖动到第二句
        playerState.seekToPosition(6_000L)
        playerState.updatePlaying(true)
        assertEquals("被腐肉所吸引", controller.sessionPlayer.mediaMetadata.title?.toString())

        // 切换显示模式为歌手栏
        controller.updateConfig(
            BluetoothLyricsConfig(
                enabled = true,
                mode = BluetoothLyricsMode.ARTIST,
                onlyWhenBluetoothConnected = true,
            )
        )
        assertEquals("夜曲", controller.sessionPlayer.mediaMetadata.title?.toString())
        assertEquals("被腐肉所吸引", controller.sessionPlayer.mediaMetadata.artist?.toString())
        assertEquals("周杰伦", controller.sessionPlayer.mediaMetadata.albumTitle?.toString())

        // 断开蓝牙：立即恢复原始元数据
        controller.updateBluetoothConnected(false)
        assertEquals("夜曲", controller.sessionPlayer.mediaMetadata.title?.toString())
        assertEquals("周杰伦", controller.sessionPlayer.mediaMetadata.artist?.toString())

        controller.release()
        scope.cancel()
    }

    @Test
    fun controller_handlesTrackTransitionOverrideAndTimedAdvance() = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val playerState = FakePlayerState(initialPlaying = true, initialPositionMs = 1_000L)
        playerState.setTrack(id = "song-a", title = "起风了", artist = "买辣椒也用券")

        val controller = BluetoothLyricsController(
            delegatePlayer = playerState.proxy,
            scope = scope,
            lyricsLoader = { meta ->
                when (meta.id) {
                    "song-a" -> syncedLyrics(
                        line(500, "这一路上走走停停"),
                        line(1_250, "顺着少年漂流的痕迹"),
                    )
                    "song-b" -> syncedLyrics(
                        line(500, "新歌第一句"),
                    )
                    else -> null
                }
            },
            metadataResolver = { playerState.currentAppMetadata },
            initialConfig = BluetoothLyricsConfig(
                enabled = true,
                mode = BluetoothLyricsMode.TITLE,
                onlyWhenBluetoothConnected = false,
            ),
            initialBluetoothConnected = false,
            ioDispatcher = Dispatchers.Unconfined,
            lookaheadMs = 0L,
        )

        delay(80L)
        assertEquals("这一路上走走停停", controller.sessionPlayer.mediaMetadata.title?.toString())

        // 模拟播放进度向前推进并等待定时调度触发切句
        playerState.positionMs = 1_300L
        delay(350L)
        assertEquals("顺着少年漂流的痕迹", controller.sessionPlayer.mediaMetadata.title?.toString())

        // 用户手动覆盖当前歌曲歌词
        controller.onLyricsOverridden(
            "song-a",
            syncedLyrics(line(0, "手动编辑后的歌词")),
        )
        assertEquals("手动编辑后的歌词", controller.sessionPlayer.mediaMetadata.title?.toString())

        // 切到下一首歌：旧歌词立即失效，载入新歌歌词
        playerState.positionMs = 800L
        playerState.setTrack(id = "song-b", title = "稻香", artist = "周杰伦")
        delay(80L)
        assertEquals("新歌第一句", controller.sessionPlayer.mediaMetadata.title?.toString())
        assertEquals("稻香 - 周杰伦", controller.sessionPlayer.mediaMetadata.artist?.toString())

        // 关闭开关：立即还原原歌名
        controller.updateConfig(BluetoothLyricsConfig(enabled = false))
        assertEquals("稻香", controller.sessionPlayer.mediaMetadata.title?.toString())

        controller.release()
        scope.cancel()
    }
}
