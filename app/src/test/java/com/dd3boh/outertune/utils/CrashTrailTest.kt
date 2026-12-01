package com.dd3boh.outertune.utils

import org.junit.Assert.*
import org.junit.Test

class CrashTrailTest {
    @Test fun `entry paths distinguish opening from scrolling`() {
        for (entry in SongListEntry.entries) {
            var time = 1_000L
            val trail = CrashTrail { time }
            trail.play(entry, 80, 14)
            time += 150
            trail.playerExpanded()
            trail.openQueue(QueueOpenEntry.TOOLBAR, 80, 14, 2)
            val opened = trail.describe()
            assertTrue(opened.contains("150 ms 前 | ${entry.label} → 请求播放"))
            assertTrue(opened.contains("0 ms 前 | 播放详情 → 点击列表"))
            assertTrue(opened.indexOf("播放详情已展开") in 1 until opened.indexOf("点击列表"))
            assertFalse(opened.contains("手动滑动"))
            trail.rows(QueueRowKind.WINDOW, 79, 14, 1)
            trail.drag(QueueRowKind.WINDOW, 12)
            val result = trail.describe()
            assertTrue(result.contains("缺少元数据的窗口=1"))
            assertTrue(result.indexOf("数据就绪") < result.indexOf("手动滑动"))
        }
    }

    @Test fun `only last twenty events and most recent earlier entry points survive`() {
        val trail = CrashTrail { 0L }
        trail.play(SongListEntry.LIBRARY, 99, 42)
        trail.play(SongListEntry.PLAYLIST, 20, 1)
        trail.openQueue(QueueOpenEntry.HANDLE, null, null, null)
        repeat(30) { trail.drag(QueueRowKind.BOARD, it) }
        val result = trail.describe()
        assertFalse(result.contains("本地歌曲"))
        assertTrue(result.contains("本地歌单详情"))
        assertTrue(result.contains("播放窗口=未知"))
        assertEquals(20, result.lines().count { "手动滑动" in it })
        assertFalse(result.contains("可见行索引=9\n"))
        trail.clear()
        assertTrue(trail.describe().contains("尚无记录"))
        assertFalse(trail.describe().contains("点击列表"))
    }

    @Test fun `navigation records only whitelisted page categories`() {
        val trail = CrashTrail()
        trail.navigate("local_playlist/private-list")
        trail.navigate("search/private-song?source=private-source")
        trail.navigate("private-scheme://private-host")
        val result = trail.describe()
        assertFalse(result.contains("private"))
        assertTrue(result.contains("本地歌单详情"))
        assertTrue(result.contains("搜索"))
        assertTrue(result.contains("其他页面"))
    }

    @Test fun `duplicate keys are classified without dropping stack cause suppressed or mapping ID`() {
        val id = "a1b2c3d4".repeat(8)
        val cause = IllegalArgumentException("Key \"${QueueRowKind.WINDOW.prefix}private-row\" was already used. If you are using LazyColumn/Row please make sure you provide a unique key for each item.")
        cause.stackTrace = arrayOf(StackTraceElement("a.b", "c", "r8-map-id-$id", 17))
        val wrapped = IllegalStateException(cause)
        wrapped.addSuppressed(IllegalArgumentException("Key \"content://private-dir/\nfile\" was already used."))
        val details = describeFailure(wrapped)
        assertEquals(id, details.mappingId)
        assertFalse(details.message.contains("private"))
        assertFalse(details.stack.contains("private"))
        for (text in listOf("当前播放队列歌曲行", "未知列表", "unique key", "Caused by:", "Suppressed:", "r8-map-id-$id:17")) {
            assertTrue(text, details.stack.contains(text))
        }
    }

    @Test fun `ordinary errors keep original stack and missing mapping stays unknown`() {
        val error = IllegalStateException("no result\n\tat a.b(r8-map-id-deadbeef:1)")
        val details = describeFailure(error)
        assertEquals(error.message, details.message)
        assertEquals(error.stackTraceToString(), details.stack)
        assertNull(details.mappingId)
    }
}
