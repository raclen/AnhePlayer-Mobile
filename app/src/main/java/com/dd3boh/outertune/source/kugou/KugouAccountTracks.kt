package com.dd3boh.outertune.source.kugou

import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KugouAccountPlaylistProtocol.PAGE_SIZE
import java.io.IOException

internal data class KugouAccountTrack(val song: MediaMetadata, val position: Long?)
internal typealias KugouAccountTrackPage = KugouAccountPage<KugouAccountTrack>

// sort 是全局位置。稳定排序保留同位置及无位置条目的接口顺序，不按歌曲 ID 去重。
internal fun List<KugouAccountTrack>.inPlaylistOrder(): List<MediaMetadata> =
    sortedWith(compareBy(nullsLast<Long>()) { it.position }).map { it.song }

/** 保留接口顺序的不可变快照；翻页只生成新的浏览结果，不重排已经交给播放器的队列。 */
internal class KugouAccountTracks(
    val pagination: KugouAccountPagination = KugouAccountPagination(),
    private val entries: List<KugouAccountTrack> = emptyList(),
    private val deferredFirst: KugouAccountTrackPage? = null,
) {
    val songs = entries.inPlaylistOrder()

    suspend fun loadMore(fetch: suspend (Int) -> KugouAccountTrackPage): KugouAccountTracks {
        val next = pagination.requireNextPage()
        if (deferredFirst != null) {
            val page = deferredFirst.pageCount() - pagination.page
            val result = fetch(page)
            check(result.rawCount == PAGE_SIZE && (result.total == null || result.total == deferredFirst.total)) {
                "酷狗歌单内容已变化，请刷新后重试"
            }
            return appendReverse(result, deferredFirst)
        }

        val result = fetch(next)
        if (next == 1) {
            val tail = result.confirmReverseOrder(fetch)
            if (tail != null) {
                val head = appendReverse(tail, result)
                // 例如 91 首的歌单，物理末页只有 1 首。最多补一页，避免首屏无法滚动。
                return if (tail.rawCount < PAGE_SIZE && head.pagination.hasMore) head.loadMore(fetch) else head
            }
        }
        return KugouAccountTracks(pagination.advance(result), entries + result.items)
    }

    private fun appendReverse(page: KugouAccountTrackPage, first: KugouAccountTrackPage): KugouAccountTracks {
        // 物理末页可能不足一页，此时仍有前面的页要读。已取过的物理首页留到最后直接复用。
        val progress = pagination.advance(page).copy(hasMore = true)
        val combined = page.items + entries
        return if (progress.page == first.pageCount() - 1) {
            KugouAccountTracks(progress.advance(first), first.items + combined)
        } else {
            KugouAccountTracks(progress, combined, first)
        }
    }
}

private fun KugouAccountTrackPage.pageCount(): Int = (requireNotNull(total).toInt() + PAGE_SIZE - 1) / PAGE_SIZE

// 只有首尾两页的位置都与全局倒序完全吻合才倒着取页，否则按原分页读取、对已加载曲目统一排序。
private suspend fun KugouAccountTrackPage.confirmReverseOrder(
    fetch: suspend (Int) -> KugouAccountTrackPage,
): KugouAccountTrackPage? {
    val count = total ?: return null
    if (count <= PAGE_SIZE || count > PAGE_SIZE * KugouAccountPagination.MAX_PAGES || items.size != PAGE_SIZE) return null
    val base = (items.first().position ?: return null) - (count - 1)
    if (base !in 0L..1L || !matchesDescending(count - 1 + base)) return null
    val last = pageCount()
    val tail = try {
        fetch(last)
    } catch (e: IOException) {
        if (e is KugouApiException && e.authenticationExpired) throw e
        return null
    }
    val tailCount = count.toInt() - (last - 1) * PAGE_SIZE
    return tail.takeIf {
        (it.total == null || it.total == count) && it.rawCount == tailCount &&
            it.items.size == tailCount && it.matchesDescending(tailCount - 1 + base)
    }
}

private fun KugouAccountTrackPage.matchesDescending(start: Long): Boolean =
    items.indices.all { items[it].position == start - it }
