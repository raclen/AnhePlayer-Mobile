package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.lyrics.LyricsResult
import com.dd3boh.outertune.models.MediaMetadata
import com.dd3boh.outertune.source.kugou.KUGOU_CONCEPT_SOURCE
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LxLyricMatcherTest {
    @Test
    fun `download rejects wrong versions and large duration differences before loading artwork`() = runBlocking {
        val loaded = mutableListOf<String>()
        val client = LxTrackMatcherClient(
            sources = listOf(LxSearchSource.QQ),
            searchSongs = { _, source ->
                listOf(
                    info(source, "live", "巷口 (Live)", "梓渝", "03:40"),
                    info(source, "instrumental", "巷口 (伴奏)", "梓渝", "03:40"),
                    info(source, "long", "巷口", "梓渝", "04:01"),
                    info(source, "good", "巷口", "梓渝", "03:40"),
                )
            },
        )
        val original = song().copy(sourceId = "123", sourceData = "original route")
        assertEquals("image", client.matchCoverAsset(original) {
            loaded += it
            "image"
        })
        assertEquals(listOf("https://example.com/good.jpg"), loaded)
        assertEquals("qs", original.source)
        assertEquals("123", original.sourceId)
        assertEquals("original route", original.sourceData)
    }

    @Test
    fun `download version rejection is symmetric and recognizes live aliases`() {
        val client = LxTrackMatcherClient(searchSongs = { _, _ -> emptyList() })
        fun candidate(title: String) = info(LxSearchSource.QQ, "1", title, "梓渝", "03:40")
        assertFalse(client.isDownloadCoverCandidate("巷口 (Live)", 220, candidate("巷口")))
        assertFalse(client.isDownloadCoverCandidate("巷口", 220, candidate("巷口 (演唱会)")))
        assertFalse(client.isDownloadCoverCandidate("巷口 (伴奏)", 220, candidate("巷口")))
        assertTrue(client.isDownloadCoverCandidate("巷口 (Live)", 220, candidate("巷口 (现场)")))
        assertTrue(client.isDownloadCoverCandidate("Alive", 220, candidate("Alive")))
    }

    @Test
    fun `download duration boundary and unknown durations remain explicit`() {
        val client = LxTrackMatcherClient(searchSongs = { _, _ -> emptyList() })
        fun candidate(duration: String?) = info(LxSearchSource.QQ, "1", "巷口", "梓渝", duration)
        assertTrue(client.isDownloadCoverCandidate("巷口", 220, candidate("04:00")))
        assertFalse(client.isDownloadCoverCandidate("巷口", 220, candidate("04:01")))
        assertFalse(client.isDownloadCoverCandidate("巷口", 220, candidate("03:19")))
        assertTrue(client.isDownloadCoverCandidate("巷口", 220, candidate(null)))
        assertTrue(client.isDownloadCoverCandidate("巷口", 0, candidate("04:01")))
    }

    @Test
    fun `download returns no artwork when every candidate conflicts`() = runBlocking {
        val client = LxTrackMatcherClient(
            sources = listOf(LxSearchSource.QQ),
            searchSongs = { _, source -> listOf(info(source, "wrong", "巷口 (伴奏)", "梓渝")) },
        )
        assertNull(client.matchCoverAsset<String>(song()) { error("must not load rejected image") })
    }

    @Test
    fun `download cover matching continues after invalid images until netease succeeds`() = runBlocking {
        val loaded = mutableListOf<String>()
        val searched = mutableListOf<LxSearchSource>()
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                searched += source
                when (source) {
                    LxSearchSource.QQ -> listOf(
                        info(source, "broken", "巷口", "梓渝"),
                        info(source, "not-image", "巷口", "梓渝"),
                    )
                    LxSearchSource.NETEASE -> listOf(
                        info(source, "wrong-artist", "巷口", "别人"),
                        info(source, "good", "巷口", "梓渝"),
                    )
                    else -> emptyList()
                }
            },
        )
        val original = song(id = "kg_original", source = "kg")
        val result = client.matchCoverAsset(original) { url ->
            loaded += url
            if (url.endsWith("good.jpg")) "actual image" else null
        }
        assertEquals("actual image", result)
        assertEquals(listOf(LxSearchSource.QQ, LxSearchSource.NETEASE), searched)
        assertEquals(listOf("https://example.com/broken.jpg", "https://example.com/not-image.jpg", "https://example.com/good.jpg"), loaded)
        assertEquals("kg", original.source)
        assertEquals("kg_original", original.id)
    }

    private fun song(
        id: String = "qs_123",
        title: String = "巷口",
        artist: String = "梓渝",
        duration: Int = 220,
        source: String? = "qs",
        localPath: String? = null,
    ) = MediaMetadata(
        id = id,
        title = title,
        artists = listOf(MediaMetadata.Artist(id = null, name = artist)),
        duration = duration,
        genre = null,
        source = source,
        localPath = localPath,
        isLocal = source == null,
    )

    private fun info(
        source: LxSearchSource,
        songId: String,
        title: String,
        singer: String,
        interval: String? = "03:40",
        picUrl: String? = "https://example.com/$songId.jpg",
    ) = LxMusicInfo(
        id = "${source.sourceId}_$songId",
        songmid = songId,
        name = title,
        singer = singer,
        source = source.sourceId,
        interval = interval,
        meta = LxMusicMeta(songId = songId, picUrl = picUrl),
    )

    @Test
    fun `skips own source and rejects unrelated titles before falling back to matching platform`() = runBlocking {
        val searchedSources = mutableListOf<LxSearchSource>()
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                searchedSources += source
                when (source) {
                    LxSearchSource.NETEASE -> listOf(
                        info(LxSearchSource.NETEASE, "1", "阴天入口", "邵言", "03:53"),
                    )
                    LxSearchSource.KUGOU -> listOf(
                        info(LxSearchSource.KUGOU, "h1", "巷口 (伴奏)", "梓渝", "03:40"),
                        info(LxSearchSource.KUGOU, "h2", "巷口", "梓渝", "03:40"),
                    )
                    else -> emptyList()
                }
            },
            fetchSongLyric = { item ->
                when (item.songmid) {
                    "1" -> "[00:00.00]错误歌词"
                    "h1" -> "[00:00.00]伴奏"
                    "h2" -> "[00:00.00]巷口 - 梓渝"
                    else -> null
                }
            },
        )

        val matched = client.matchLyric(song(id = "tx_abc", source = "tx"))
        assertEquals("[00:00.00]巷口 - 梓渝", matched)
        assertFalse(LxSearchSource.QQ in searchedSources)
        assertEquals(listOf(LxSearchSource.NETEASE, LxSearchSource.KUGOU), searchedSources)
    }

    @Test
    fun `kugou concept skips public kugou search and matches via other public sources`() = runBlocking {
        val searchedSources = mutableListOf<LxSearchSource>()
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                searchedSources += source
                if (source == LxSearchSource.QQ) {
                    listOf(info(LxSearchSource.QQ, "004N1WI313yVZh", "巷口", "梓渝", "03:40"))
                } else {
                    emptyList()
                }
            },
            fetchSongLyric = { item ->
                if (item.source == "tx") "[00:18.05]窗外雨停 风带着柳" else null
            },
        )

        val matched = client.matchLyric(song(id = "kgc_1", source = KUGOU_CONCEPT_SOURCE))
        assertEquals("[00:18.05]窗外雨停 风带着柳", matched)
        assertFalse(LxSearchSource.KUGOU in searchedSources)
    }

    @Test
    fun `local song with dash title or unknown artist matches cover and lyric accurately`() = runBlocking {
        val queriesSeen = mutableListOf<String>()
        val client = LxTrackMatcherClient(
            searchSongs = { query, source ->
                queriesSeen += query
                if (source == LxSearchSource.QQ && query == "晴天 周杰伦") {
                    listOf(
                        info(LxSearchSource.QQ, "bad", "晴天", "周杰伦", "00:15", picUrl = "https://bad.jpg"),
                        info(LxSearchSource.QQ, "good", "晴天", "周杰伦", "04:29", picUrl = "https://good.jpg"),
                    )
                } else {
                    emptyList()
                }
            },
            fetchSongCover = { it.meta.picUrl },
            fetchSongLyric = { item ->
                if (item.songmid == "good") "[00:00.00]晴天 - 周杰伦" else "[00:00.00]铃声版"
            },
        )

        val dashedLocal = song(
            id = "local_1",
            title = "周杰伦 - 晴天",
            artist = "<unknown>",
            duration = 269,
            source = null,
            localPath = "/storage/emulated/0/Music/周杰伦 - 晴天.mp3",
        )
        assertEquals("https://good.jpg", client.matchCover(dashedLocal))
        assertEquals("[00:00.00]晴天 - 周杰伦", client.matchLyric(dashedLocal))
        assertTrue(queriesSeen.contains("晴天 周杰伦"))

        val noMatchClient = LxTrackMatcherClient(
            searchSongs = { _, _ ->
                listOf(info(LxSearchSource.NETEASE, "x", "完全不相关的歌", "别人", "03:40"))
            },
            fetchSongCover = { it.meta.picUrl },
            fetchSongLyric = { "[00:00.00]不该返回" },
        )
        assertNull(noMatchClient.matchLyric(song()))
        assertNull(noMatchClient.matchCover(song()))
    }

    @Test
    fun `multi-artist order normalization scores matching track highest`() {
        val client = LxTrackMatcherClient(searchSongs = { _, _ -> emptyList() })
        val ranked = client.rankCandidates(
            items = listOf(
                info(LxSearchSource.QQ, "1", "珊瑚海", "周杰伦 / 别人", "04:15"),
                info(LxSearchSource.QQ, "2", "珊瑚海", "梁心颐 / 周杰伦", "04:15"),
            ),
            targetTitle = "珊瑚海",
            targetArtist = "周杰伦、梁心颐",
            targetDurationSec = 255,
            strict = true,
        )
        assertEquals("2", ranked.first().songmid)
    }

    @Test
    fun `manual searchAllLyrics emits labeled results across platforms`() = runBlocking {
        val results = mutableListOf<LyricsResult>()
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                when (source) {
                    LxSearchSource.QQ -> listOf(info(LxSearchSource.QQ, "q1", "巷口", "梓渝"))
                    LxSearchSource.KUWO -> listOf(info(LxSearchSource.KUWO, "k1", "巷口", "梓渝"))
                    else -> emptyList()
                }
            },
            fetchSongLyric = { item -> "[00:00.00]${item.source}歌词" },
        )

        client.searchAllLyrics("巷口", "梓渝", 220) { results += it }
        assertEquals(2, results.size)
        assertTrue(results.any { it.providerName == "QQ 音乐 · 巷口 - 梓渝" && it.lyrics == "[00:00.00]tx歌词" })
        assertTrue(results.any { it.providerName == "酷我 · 巷口 - 梓渝" && it.lyrics == "[00:00.00]kw歌词" })
    }

    @Test
    fun `rejects different artist when song artist is known even if title and duration match`() = runBlocking {
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                when (source) {
                    LxSearchSource.QQ -> listOf(
                        info(LxSearchSource.QQ, "other1", "石头记", "陈慧娴", "04:30"),
                    )
                    LxSearchSource.NETEASE -> listOf(
                        info(LxSearchSource.NETEASE, "other2", "石头记", "某翻唱歌手", "04:30"),
                    )
                    else -> emptyList()
                }
            },
            fetchSongLyric = { "纯文本不同步的其它歌手歌词" },
        )

        val matched = client.matchLyric(
            song(
                id = "local_shi_tou_ji",
                title = "石头记",
                artist = "达明一派",
                duration = 270,
                source = null,
                localPath = "/storage/emulated/0/Music/石头记.mp3",
            )
        )
        assertNull(matched)
    }

    @Test
    fun `prefers synced lyrics over unsynced lyrics and normalizes traditional Chinese`() = runBlocking {
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                when (source) {
                    LxSearchSource.QQ -> listOf(
                        info(LxSearchSource.QQ, "q_unsynced", "石頭記", "達明一派", "04:30"),
                    )
                    LxSearchSource.NETEASE -> listOf(
                        info(LxSearchSource.NETEASE, "wy_synced", "石頭記", "達明一派", "04:30"),
                    )
                    else -> emptyList()
                }
            },
            fetchSongLyric = { item ->
                when (item.songmid) {
                    "q_unsynced" -> "看尽了世事变幻"
                    "wy_synced" -> "[00:18.00]看尽了世事变幻"
                    else -> null
                }
            },
        )

        val matched = client.matchLyric(
            song(
                id = "local_shi_tou_ji_2",
                title = "石头记",
                artist = "达明一派",
                duration = 270,
                source = null,
                localPath = "/storage/emulated/0/Music/石头记.mp3",
            )
        )
        assertEquals("[00:18.00]看尽了世事变幻", matched)
    }

    @Test
    fun `searchAllCovers emits cover results across platforms`() = runBlocking {
        val covers = mutableListOf<CoverResult>()
        val client = LxTrackMatcherClient(
            searchSongs = { _, source ->
                if (source == LxSearchSource.QQ) {
                    listOf(info(LxSearchSource.QQ, "c1", "石头记", "达明一派", picUrl = "https://example.com/c1.jpg"))
                } else {
                    emptyList()
                }
            },
            fetchSongCover = { it.meta.picUrl },
        )

        client.searchAllCovers("石头记", "达明一派", 270) { covers += it }
        assertEquals(1, covers.size)
        assertEquals("https://example.com/c1.jpg", covers.first().coverUrl)
        assertEquals("QQ 音乐", covers.first().sourceName)
    }
}
