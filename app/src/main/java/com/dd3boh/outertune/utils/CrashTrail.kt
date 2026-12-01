package com.dd3boh.outertune.utils

import java.util.ArrayDeque
import java.util.Collections
import java.util.IdentityHashMap

internal enum class SongListEntry(val label: String) { LIBRARY("本地歌曲"), PLAYLIST("本地歌单详情"), AUTO_PLAYLIST("自动歌单详情") }

internal enum class QueueOpenEntry(val label: String) {
    TOOLBAR("详情页工具栏"), LANDSCAPE("横屏详情页"), HANDLE("队列展开按钮")
}

internal enum class QueueRowKind(val prefix: String, val label: String) {
    WINDOW("queue-window:", "当前播放队列歌曲行"),
    SNAPSHOT("queue-snapshot:", "已保存队列歌曲行"),
    BOARD("queue-board:", "队列目录行"),
}

/** 只接受已知事件、枚举和计数。正常操作只写内存，不把路由参数、歌曲、URL 或普通运行日志带进崩溃报告。 */
internal class CrashTrail(private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private data class Entry(val time: Long, val text: String)
    private val recent = ArrayDeque<Entry>()
    private var lastLocalPlay: Entry? = null
    private var lastOpen: Entry? = null

    @Synchronized private fun record(text: String) {
        if (recent.size == 20) recent.removeFirst()
        recent.addLast(Entry(nowMs(), text))
    }

    fun navigate(route: String?) {
        val page = when (route?.substringBefore('/')?.substringBefore('?')) {
            "songs" -> "本地歌曲"
            "playlists" -> "歌单列表"
            "local_playlist" -> "本地歌单详情"
            "auto_playlist" -> "自动歌单详情"
            "online_playlist" -> "在线歌单或榜单详情"
            "player" -> "播放详情"
            "home" -> "最近播放"
            "library" -> "媒体库"
            "artist", "artists" -> "音乐人"
            "album", "albums" -> "专辑"
            "history" -> "播放历史"
            "stats" -> "播放统计"
            "toplist" -> "排行榜"
            "recommend-sheets" -> "热门歌单"
            "netease-recommend" -> "网易云推荐"
            "download" -> "下载"
            "radio" -> "电台"
            "folders" -> "文件夹"
            "search" -> "搜索"
            "kugou" -> "酷狗专区"
            "settings" -> "设置"
            else -> "其他页面"
        }
        record("导航页面：$page")
    }

    @Synchronized fun play(entry: SongListEntry, count: Int, index: Int) {
        record("${entry.label} → 请求播放；列表项=$count，点击索引=$index")
        lastLocalPlay = recent.last
    }

    fun playerExpanded() = record("播放详情已展开")

    @Synchronized fun openQueue(entry: QueueOpenEntry, windows: Int?, index: Int?, queues: Int?) {
        record("播放详情 → 点击列表（${entry.label}）；播放窗口=${windows ?: "未知"}，当前播放索引=${index ?: "未知"}，队列数=${queues ?: "未知"}")
        lastOpen = recent.last
    }

    fun rows(kind: QueueRowKind, count: Int, index: Int, missingMetadata: Int = 0) =
        record("${kind.label}数据就绪；行数=$count，当前索引=$index" +
            if (kind == QueueRowKind.WINDOW) "，缺少元数据的窗口=$missingMetadata" else "")

    fun drag(kind: QueueRowKind, firstVisible: Int) = record("开始手动滑动${kind.label}；首个可见行索引=$firstVisible")

    @Synchronized fun clear() {
        recent.clear()
        lastLocalPlay = null
        lastOpen = null
    }

    @Synchronized fun describe(): String {
        val now = nowMs()
        return buildString {
            val earlier = listOfNotNull(lastLocalPlay, lastOpen).filter { it !in recent }.sortedBy { it.time }
            if (earlier.isNotEmpty()) {
                appendLine("较早的关键操作（本次进程中最后一次本地点歌或打开列表，不代表当前状态）：")
                for ((time, text) in earlier) appendLine("  ${now - time} ms 前 | $text")
            }
            appendLine("最近操作与队列状态（由早到晚，距采样时间；索引从 0 开始，-1 表示未选中）：")
            if (recent.isEmpty()) appendLine("本次进程尚无记录")
            for ((time, text) in recent) appendLine("  ${now - time} ms 前 | $text")
        }.trimEnd()
    }
}

internal data class CrashFailureDetails(val message: String, val stack: String, val mappingId: String?)

private val mappingFile = Regex("""r8-map-id-([0-9a-fA-F]{7,64})""")

internal fun describeFailure(error: Throwable): CrashFailureDetails {
    var message = error.message ?: "（无异常描述）"
    var stack = error.stackTraceToString()
    var mappingId: String? = null
    // 只替换异常消息中的原始 key；不跨行匹配整个堆栈，保留 cause、suppressed 和 R8 行号。
    val pending = ArrayDeque<Throwable>().apply { add(error) }
    val visited = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    while (pending.isNotEmpty()) {
        val next = pending.removeFirst()
        if (!visited.add(next)) continue
        if (mappingId == null) mappingId = next.stackTrace.firstNotNullOfOrNull { frame ->
            frame.fileName?.let { mappingFile.matchEntire(it)?.groupValues?.get(1) }
        }
        next.cause?.let(pending::addLast)
        next.suppressed.forEach(pending::addLast)
        val raw = next.message ?: continue
        if (next !is IllegalArgumentException || !raw.startsWith("Key \"")) continue
        val end = raw.lastIndexOf("\" was already used.")
        if (end < 5) continue
        val kind = QueueRowKind.entries.firstOrNull { raw.startsWith(it.prefix, startIndex = 5) }
        val safe = "Key \"[${kind?.label ?: "未知列表"}，原值已隐藏]" + raw.substring(end)
        message = message.replace(raw, safe)
        stack = stack.replace(raw, safe)
    }
    return CrashFailureDetails(message, stack, mappingId)
}
