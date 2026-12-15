package com.dd3boh.outertune.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy
import java.util.concurrent.CopyOnWriteArrayList

class AudioFadeControllerTest {

    private class FakePlayerState(
        initialIndex: Int = 0,
        initialItemCount: Int = 6,
        initialPlaying: Boolean = true,
    ) {
        var currentIndex: Int = initialIndex
        var itemCount: Int = initialItemCount
        var playWhenReady: Boolean = initialPlaying
        var playbackState: Int = if (initialPlaying) Player.STATE_READY else Player.STATE_READY
        var isPlaying: Boolean = initialPlaying
        var volume: Float = 1f
        val seekHistory = mutableListOf<Int>()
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
                "getIsPlaying", "isPlaying" -> isPlaying
                "getPlayWhenReady" -> playWhenReady
                "setPlayWhenReady" -> {
                    val value = args?.get(0) as Boolean
                    if (playWhenReady != value) {
                        playWhenReady = value
                        val wasPlaying = isPlaying
                        isPlaying = value && playbackState == Player.STATE_READY
                        listeners.forEach {
                            it.onPlayWhenReadyChanged(value, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                        }
                        if (wasPlaying != isPlaying) {
                            listeners.forEach { it.onIsPlayingChanged(isPlaying) }
                        }
                    }
                    Unit
                }
                "play" -> {
                    if (!playWhenReady) {
                        playWhenReady = true
                        val wasPlaying = isPlaying
                        isPlaying = playbackState == Player.STATE_READY
                        listeners.forEach {
                            it.onPlayWhenReadyChanged(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                        }
                        if (wasPlaying != isPlaying) {
                            listeners.forEach { it.onIsPlayingChanged(isPlaying) }
                        }
                    }
                    Unit
                }
                "pause" -> {
                    if (playWhenReady) {
                        playWhenReady = false
                        val wasPlaying = isPlaying
                        isPlaying = false
                        listeners.forEach {
                            it.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                        }
                        if (wasPlaying) {
                            listeners.forEach { it.onIsPlayingChanged(false) }
                        }
                    }
                    Unit
                }
                "getCurrentMediaItemIndex" -> currentIndex
                "getMediaItemCount" -> itemCount
                "getPlaybackState" -> playbackState
                "getVolume" -> volume
                "setVolume" -> {
                    volume = args?.get(0) as Float
                    Unit
                }
                "prepare" -> Unit
                "seekToDefaultPosition" -> {
                    val target = if (args != null && args.isNotEmpty()) args[0] as Int else currentIndex
                    seekToIndex(target)
                    Unit
                }
                "seekTo" -> {
                    if (args != null && args.size >= 2 && args[0] is Int) {
                        seekToIndex(args[0] as Int)
                    }
                    Unit
                }
                "seekToNext", "seekToNextMediaItem" -> {
                    seekToIndex((currentIndex + 1).coerceAtMost(itemCount - 1))
                    Unit
                }
                "seekToPrevious", "seekToPreviousMediaItem" -> {
                    seekToIndex((currentIndex - 1).coerceAtLeast(0))
                    Unit
                }
                "setMediaItems" -> {
                    val items = args?.get(0) as? List<*>
                    itemCount = items?.size ?: 0
                    if (args != null && args.size >= 3 && args[1] is Int) {
                        currentIndex = args[1] as Int
                    } else if (args != null && args.size >= 2 && args[1] == true) {
                        currentIndex = 0
                    }
                    Unit
                }
                "setMediaItem" -> {
                    itemCount = 1
                    currentIndex = 0
                    Unit
                }
                "clearMediaItems" -> {
                    itemCount = 0
                    playbackState = Player.STATE_IDLE
                    isPlaying = false
                    listeners.forEach { it.onPlaybackStateChanged(Player.STATE_IDLE) }
                    Unit
                }
                "stop" -> {
                    playbackState = Player.STATE_IDLE
                    isPlaying = false
                    listeners.forEach { it.onPlaybackStateChanged(Player.STATE_IDLE) }
                    Unit
                }
                "equals" -> false
                "hashCode" -> System.identityHashCode(this)
                "toString" -> "FakePlayer"
                else -> defaultReturnValue(method.returnType)
            }
        } as Player

        private fun seekToIndex(target: Int) {
            currentIndex = target
            seekHistory.add(target)
            listeners.forEach {
                it.onMediaItemTransition(MediaItem.fromUri("https://example.com/$target"), Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            }
        }

        private fun defaultReturnValue(type: Class<*>): Any? = when (type) {
            Boolean::class.javaPrimitiveType -> false
            Int::class.javaPrimitiveType -> 0
            Long::class.javaPrimitiveType -> 0L
            Float::class.javaPrimitiveType -> 0f
            Double::class.javaPrimitiveType -> 0.0
            else -> null
        }
    }

    private fun newController(
        state: FakePlayerState,
        durationMs: Int = 100,
    ): Pair<AudioFadeController, CoroutineScope> {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = AudioFadeController(
            exoPlayer = state.proxy,
            scope = scope,
            initialEnabled = true,
            initialDurationMs = durationMs,
            initialBaseVolume = 1f,
            elapsedRealtimeMs = { System.nanoTime() / 1_000_000L },
        )
        return controller to scope
    }

    private suspend fun waitUntil(timeoutMs: Long = 2000L, predicate: () -> Boolean) {
        val deadline = System.nanoTime() / 1_000_000L + timeoutMs
        while (!predicate() && System.nanoTime() / 1_000_000L < deadline) {
            delay(10L)
        }
    }

    @Test
    fun `queue item click calling seekToDefaultPosition then prepare and playWhenReady switches track and restores volume`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            controller.player.seekToDefaultPosition(3)
            controller.player.prepare()
            controller.player.playWhenReady = true

            waitUntil { state.currentIndex == 3 && state.volume >= 0.99f }

            assertEquals(3, state.currentIndex)
            assertEquals(listOf(3), state.seekHistory)
            assertTrue(state.isPlaying)
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `landscape queue click calling seekToDefaultPosition then play switches track and restores volume`() = runBlocking {
        val state = FakePlayerState(initialIndex = 1, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            controller.player.seekToDefaultPosition(4)
            controller.player.play()

            waitUntil { state.currentIndex == 4 && state.volume >= 0.99f }

            assertEquals(4, state.currentIndex)
            assertTrue(state.isPlaying)
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `rapid queue clicks replace pending absolute target without loading intermediate song`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            controller.player.seekToDefaultPosition(2)
            controller.player.playWhenReady = true
            delay(20L)
            controller.player.seekToDefaultPosition(5)
            controller.player.playWhenReady = true

            waitUntil { state.currentIndex == 5 && state.volume >= 0.99f }

            assertEquals(5, state.currentIndex)
            assertEquals(listOf(5), state.seekHistory)
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `seeking back to current index cancels pending skip and restores volume`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            controller.player.seekToDefaultPosition(3)
            delay(20L)
            controller.player.seekToDefaultPosition(0)

            waitUntil { state.volume >= 0.99f }
            delay(150L)

            assertEquals(0, state.currentIndex)
            assertEquals(listOf(0), state.seekHistory)
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `replacing media items cancels stale pending skip and restores volume`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            controller.player.seekToDefaultPosition(4)
            delay(20L)
            controller.player.setMediaItems(
                mutableListOf(MediaItem.fromUri("https://example.com/new0"), MediaItem.fromUri("https://example.com/new1")),
                0,
                0L,
            )

            waitUntil { state.volume >= 0.99f }
            delay(150L)

            assertEquals(0, state.currentIndex)
            assertTrue(state.seekHistory.isEmpty())
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `skipping during pause fade-out completes pause instead of playing muted`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state, durationMs = 200)
        try {
            controller.player.pause()
            assertFalse(controller.player.playWhenReady)

            controller.player.seekToNext()

            assertEquals(1, state.currentIndex)
            assertFalse(state.playWhenReady)
            assertFalse(state.isPlaying)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `clicking queue song during pause fade-out switches track and resumes with fade in`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state, durationMs = 200)
        try {
            controller.player.pause()
            delay(20L)

            controller.player.seekToDefaultPosition(3)
            controller.player.prepare()
            controller.player.playWhenReady = true

            waitUntil { state.currentIndex == 3 && state.isPlaying && state.volume >= 0.99f }

            assertEquals(3, state.currentIndex)
            assertTrue(state.playWhenReady)
            assertTrue(state.isPlaying)
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }

    @Test
    fun `buffering after skip still fades in when playback becomes ready`() = runBlocking {
        val state = FakePlayerState(initialIndex = 0, initialPlaying = true)
        val (controller, scope) = newController(state)
        try {
            state.listeners.add(object : Player.Listener {
                override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                    if (state.currentIndex == 2) {
                        state.playbackState = Player.STATE_BUFFERING
                        state.isPlaying = false
                        state.listeners.forEach { it.onPlaybackStateChanged(Player.STATE_BUFFERING) }
                        state.listeners.forEach { it.onIsPlayingChanged(false) }
                    }
                }
            })

            controller.player.seekToDefaultPosition(2)
            controller.player.prepare()
            controller.player.playWhenReady = true

            waitUntil { state.currentIndex == 2 && !state.isPlaying }
            assertEquals(0f, state.volume, 0.01f)

            state.playbackState = Player.STATE_READY
            state.isPlaying = true
            state.listeners.forEach { it.onPlaybackStateChanged(Player.STATE_READY) }
            state.listeners.forEach { it.onIsPlayingChanged(true) }

            waitUntil { state.volume >= 0.99f }
            assertEquals(1f, state.volume, 0.01f)
        } finally {
            controller.release()
            scope.cancel()
        }
    }
}
