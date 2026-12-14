package com.dd3boh.outertune.source.lx

import com.dd3boh.outertune.models.MediaMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** 仅注入假的搜索传输与 resolver，不访问网络、不创建播放器或 UI。 */
class LxPlaybackFallbackTest {
    @Test fun `native failure can try the second strict candidate without repeating search`() = runBlocking {
        var searches = 0
        val client = simpleClient(search = { _, _ -> searches++; listOf(info("one"), info("two")) })
        assertEquals("tx_one", client.next()?.song?.id)
        assertEquals("tx_two", client.next()?.song?.id)
        assertNull(client.next())
        assertEquals(1, searches)
    }
    @Test
    fun `resolver receives complete candidate metadata without changing original route`() = runBlocking {
        val original = song().copy(sourceId = "original-id", sourceData = "original-data")
        val snapshot = original.copy()
        val candidate = info("complete").copy(
            hash = "candidate-hash",
            mid = "candidate-mid",
            musicId = "candidate-music-id",
            songId = "candidate-numeric-id",
            strMediaMid = "candidate-media-mid",
            albumMid = "candidate-album-mid",
            raw = buildJsonObject { put("catalogue", "candidate-only") },
            meta = LxMusicMeta(
                songId = "candidate-route-id",
                albumName = "候选专辑",
                albumId = "candidate-album-id",
                picUrl = "https://image.example/candidate.jpg",
                qualitys = listOf(LxQuality("flac", "12 MB")),
                _qualitys = mapOf("flac" to LxQualityInfo("12 MB")),
                id = "candidate-meta-id",
                strMediaMid = "candidate-meta-media-mid",
                albumMid = "candidate-meta-album-mid",
            ),
        )
        var resolved: MediaMetadata? = null
        val client = LxPlaybackFallbackClient(
            original = original,
            searchSongs = { _, _ -> listOf(candidate) },
            resolveSong = { resolved = it; URL },
            sources = listOf(LxSearchSource.QQ),
        )

        val result = client.next()!!
        assertSame(resolved, result.song)
        assertEquals(candidate.id, result.song.id)
        assertEquals(candidate.source, result.song.source)
        assertEquals(candidate.meta.songId, result.song.sourceId)
        assertEquals(candidate, lxJson.decodeFromString<LxMusicInfo>(result.song.sourceData!!))
        assertEquals(candidate.meta.albumId, result.song.album?.id)
        assertEquals(candidate.meta.picUrl, result.song.thumbnailUrl)
        assertEquals(URL, result.url)
        assertEquals(snapshot, original)
        assertNull(client.next())
    }

    @Test
    fun `qishui raw track and large string identifiers reach resolver unchanged`() = runBlocking {
        val id = "7123456789012345678"
        val candidate = info("qishui", source = LxSearchSource.QISHUI).copy(
            songmid = id,
            raw = buildJsonObject {
                put("id", id)
                put("vid", "candidate-video")
                put("duration", 220_000)
            },
            meta = LxMusicMeta(songId = id),
        )
        val client = LxPlaybackFallbackClient(
            original = song(source = "kg"),
            searchSongs = { _, _ -> listOf(candidate) },
            resolveSong = {
                val mapped = lxJson.decodeFromString<LxMusicInfo>(it.sourceData!!)
                assertEquals(candidate, mapped)
                assertEquals(id, it.sourceId)
                URL
            },
            sources = listOf(LxSearchSource.QISHUI),
        )
        assertEquals("qs", client.next()?.song?.source)
    }

    @Test
    fun `substring titles and arbitrary bracket annotations never match`() = runBlocking {
        for (title in listOf("巷口的风", "我的巷口", "巷口 (另一首歌)", "巷口 (国语)")) {
            assertNull(match(song(), listOf(info(title = title))))
        }
        assertEquals("tx_exact", match(song(), listOf(info("substring", title = "巷口的风"), info("exact")))?.song?.id)
    }

    @Test
    fun `traditional simplified fullwidth and punctuation titles and singers normalize equally`() = runBlocking {
        val original = song(title = "愛，夢！", artists = listOf("張學友"))
        val candidate = info(title = "爱·梦", singer = "张学友")
        assertNotNull(match(original, listOf(candidate)))
        assertNotNull(match(song(title = "Ａｌｉｖｅ！", artists = listOf("Ａｎｎ． Lee")),
            listOf(info(title = "alive", singer = "Ann Lee"))))
        assertNotNull(match(song(title = "後來"), listOf(info(title = "后来"))))
    }

    @Test
    fun `live concert and stage aliases recognize each other in both directions`() = runBlocking {
        val versions = listOf("Live", "演唱会", "现场", "現場版")
        for (originalVersion in versions) {
            for (candidateVersion in versions) {
                assertNotNull(match(song(title = "巷口 ($originalVersion)"),
                    listOf(info(title = "巷口【$candidateVersion】"))))
            }
        }
        assertNotNull(match(song(title = "巷口 Live Version"), listOf(info(title = "巷口现场版"))))
        assertNotNull(match(song(title = "巷口（Live）！"), listOf(info(title = "巷口现场版"))))
        assertNotNull(match(song(title = "巷口 (Live) DJ"), listOf(info(title = "巷口【现场、DJ】"))))
        assertNull(match(song(title = "巷口 (2020 Live)"), listOf(info(title = "巷口 (2021 Live)"))))
    }

    @Test
    fun `all version conflicts are rejected symmetrically`() = runBlocking {
        val versions = listOf(
            "Live", "演唱会", "现场", "伴奏", "Instrumental", "Karaoke", "纯音乐",
            "DJ", "Remix", "翻唱", "Cover", "清唱", "Acapella", "A Cappella",
            "片段", "试听", "铃声", "Acoustic", "Unplugged", "Demo", "Remastered",
            "Radio Edit", "Extended Mix", "Sped Up", "Slowed Down",
        )
        for (version in versions) {
            val variant = "巷口 ($version)"
            assertNull(match(song(), listOf(info(title = variant))))
            assertNull(match(song(title = variant), listOf(info())))
        }
        assertNull(match(song(title = "巷口 (DJ)"), listOf(info(title = "巷口 (Remix)"))))
        assertNull(match(song(title = "巷口 (Live Remix)"), listOf(info(title = "巷口 (Live)"))))
        assertNull(match(song(title = "巷口 (無伴奏)"), listOf(info(title = "巷口 (伴奏)"))))
        assertNotNull(match(song(title = "巷口 (無伴奏)"), listOf(info(title = "巷口 (清唱)"))))
        assertNotNull(match(song(title = "巷口 (Cover)"), listOf(info(title = "巷口 (翻唱版)"))))
        assertNotNull(match(song(title = "巷口 (清唱)"), listOf(info(title = "巷口 (A Cappella)"))))
    }

    @Test
    fun `english substrings are not version tokens`() = runBlocking {
        for ((originalTitle, wrongTitle) in listOf(
            "Alive" to "A (Live)",
            "Discovery" to "Disy (Cover)",
            "Recover" to "Re (Cover)",
            "Adjective" to "Aective (DJ)",
            "Live Forever" to "Forever (Live)",
            "Cover Me" to "Me (Cover)",
        )) {
            assertNotNull(match(song(title = originalTitle), listOf(info(title = originalTitle))))
            assertNull(match(song(title = originalTitle), listOf(info(title = wrongTitle))))
            assertNull(match(song(title = wrongTitle), listOf(info(title = originalTitle))))
        }
        assertNull(match(song(title = "Alive"), listOf(info(title = "Alive (Live)"))))
        assertNotNull(match(song(title = "Live"), listOf(info(title = "Live"))))
        assertNotNull(match(song(title = "Live (Remix)"), listOf(info(title = "Live (混音)"))))
    }

    @Test
    fun `known singers require exact tokens instead of substring or partial names`() = runBlocking {
        for (singer in listOf("Annie", "JoAnn", "Ann Lee", "unknown", "", "Ann / Bob")) {
            assertNull(match(song(artists = listOf("Ann")), listOf(info(singer = singer))))
        }
        assertNull(match(song(artists = listOf("周杰伦")), listOf(info(singer = "周杰伦翻唱团"))))
        assertNull(match(song(artists = listOf("Ann Lee")), listOf(info(singer = "Annlee"))))
        assertNull(match(song(artists = listOf("Simon and Garfunkel")), listOf(info(singer = "Simon / Garfunkel"))))
        assertNotNull(match(song(artists = listOf("Ann")), listOf(info(singer = "ANN"))))
    }

    @Test
    fun `duets require every original singer and no additional singers`() = runBlocking {
        val original = song(artists = listOf("张学友", "陈奕迅"))
        for (singer in listOf("张学友", "陈奕迅", "张学友 / 陈奕迅 / 王菲", "张学友 / 陈奕迅乐团")) {
            assertNull(match(original, listOf(info(singer = singer))))
        }
        assertNotNull(match(original, listOf(info(singer = "陳奕迅、張學友"))))
        assertNotNull(match(song(artists = listOf("Ann feat. Bob")), listOf(info(singer = "Bob & Ann"))))
    }

    @Test
    fun `duration tolerance is inclusive five seconds in either direction`() = runBlocking {
        for (interval in listOf("03:35", "03:40", "03:45", "00:03:40")) {
            assertNotNull(match(song(), listOf(info(interval = interval))))
        }
        for (interval in listOf("03:34", "03:46", "04:00", "01:03:40")) {
            assertNull(match(song(), listOf(info(interval = interval))))
        }
    }

    @Test
    fun `unknown duration is allowed only with strict matching title and known singers`() = runBlocking {
        for (interval in listOf(null, "", "00:00", "not-a-duration")) {
            assertNotNull(match(song(), listOf(info(interval = interval))))
            assertNull(match(song(), listOf(info(title = "巷口的风", interval = interval))))
            assertNull(match(song(), listOf(info(singer = "别人", interval = interval))))
        }
        for (duration in listOf(-1, 0)) {
            assertNotNull(match(song(duration = duration), listOf(info())))
            assertNotNull(match(song(duration = duration), listOf(info(interval = null))))
            assertNull(match(song(duration = duration), listOf(info(title = "巷口 (Live)", interval = null))))
        }
    }

    @Test
    fun `missing or unknown original singers require known duration and exact full title`() = runBlocking {
        val unknownArtists = listOf(emptyList(), listOf(""), listOf("<unknown>"), listOf("未知歌手"),
            listOf("Various Artists"), listOf("群星"), listOf("N/A"))
        for (artists in unknownArtists) {
            val original = song(artists = artists)
            assertNotNull(match(original, listOf(info(interval = "03:45"))))
            assertNotNull(match(original, listOf(info(singer = "unknown"))))
            assertNull(match(original, listOf(info(interval = "03:46"))))
            assertNull(match(original, listOf(info(interval = null))))
            assertNull(match(original.copy(duration = -1), listOf(info())))
            assertNull(match(original.copy(duration = 0), listOf(info())))
            assertNull(match(original, listOf(info(title = "巷口的风"))))
            assertNull(match(original.copy(title = "巷口 (Live)"), listOf(info(title = "巷口 (现场)"))))
        }
        assertNotNull(match(song(title = "愛·夢", artists = emptyList()), listOf(info(title = "爱梦"))))
    }

    @Test
    fun `malformed duration is never salvaged into a known duration`() = runBlocking {
        for (interval in listOf("bad:03:40", "03:bad:40", "03:60", "-1:40", "999999999999:40", "220")) {
            assertNull(match(song(artists = emptyList()), listOf(info(interval = interval))))
        }
    }

    @Test
    fun `exact title ranks above live alias album and duration advantages`() = runBlocking {
        val original = song(title = "巷口 (Live)")
        val candidates = listOf(
            info("alias", title = "巷口 (现场)", interval = "03:40"),
            info("exact", title = original.title, album = "其他专辑", interval = "03:45"),
        )
        assertEquals("tx_exact", match(original, candidates)?.song?.id)
    }

    @Test
    fun `same singer order ranks above album and duration advantages`() = runBlocking {
        val original = song(artists = listOf("Ann", "Bob"))
        val candidates = listOf(
            info("reversed", singer = "Bob / Ann"),
            info("same-order", singer = "Ann / Bob", album = "其他专辑", interval = "03:45"),
        )
        assertEquals("tx_same-order", match(original, candidates)?.song?.id)
    }

    @Test
    fun `same album ranks above closer duration and traditional albums normalize`() = runBlocking {
        val original = song().copy(album = MediaMetadata.Album("original-album", "愛夢"))
        val candidates = listOf(
            info("closer", album = "其他专辑"),
            info("same-album", album = "爱梦", interval = "03:45"),
        )
        assertEquals("tx_same-album", match(original, candidates)?.song?.id)
    }

    @Test
    fun `closer known duration ranks above unknown duration with stable ties`() = runBlocking {
        val candidates = listOf(
            info("unknown", interval = null),
            info("farther", interval = "03:45"),
            info("closest", interval = "03:39"),
            info("tie", interval = "03:41"),
        )
        assertEquals("tx_closest", match(song(), candidates)?.song?.id)
    }

    @Test
    fun `search failure mismatch and resolve failure continue to another platform`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        val resolved = mutableListOf<String>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source ->
                searched += source
                when (source) {
                    LxSearchSource.KUGOU -> throw IllegalStateException("fake transport failed")
                    LxSearchSource.QQ -> listOf(info("wrong", singer = "别人"), info("broken"))
                    else -> listOf(info("good", source = source))
                }
            },
            resolveSong = {
                resolved += it.id
                if (it.id == "tx_broken") throw IllegalStateException("fake resolver failed")
                URL
            },
        )
        assertEquals("kw_good", client.next()?.song?.id)
        assertEquals(listOf(LxSearchSource.KUGOU, LxSearchSource.QQ, LxSearchSource.KUWO), searched)
        assertEquals(listOf("tx_broken", "kw_good"), resolved)
        assertEquals("wy_good", client.next()?.song?.id)
        assertNull(client.next())
    }

    @Test
    fun `resolve exception and invalid url continue with second candidate in same platform`() = runBlocking {
        for (invalidUrl in listOf<String?>(null, "ftp://audio.example/song.mp3")) {
            val resolved = mutableListOf<String>()
            val client = LxPlaybackFallbackClient(
                original = song(),
                searchSongs = { _, _ -> listOf(info("bad"), info("good")) },
                resolveSong = {
                    resolved += it.id
                    if (it.id == "tx_bad") invalidUrl ?: throw IllegalStateException("fake resolver failed") else URL
                },
                sources = listOf(LxSearchSource.QQ),
            )
            assertEquals("tx_good", client.next()?.song?.id)
            assertEquals(listOf("tx_bad", "tx_good"), resolved)
            assertNull(client.next())
        }
    }

    @Test
    fun `at most two matching candidates are resolved per platform`() = runBlocking {
        val resolved = mutableListOf<String>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source ->
                if (source == LxSearchSource.QQ) listOf(info("one"), info("two"), info("three"))
                else listOf(info("other-platform", source = source))
            },
            resolveSong = {
                resolved += it.id
                if (it.source == "tx") "not-a-url" else URL
            },
            sources = listOf(LxSearchSource.QQ, LxSearchSource.KUWO),
        )
        assertEquals("kw_other-platform", client.next()?.song?.id)
        assertEquals(listOf("tx_one", "tx_two", "kw_other-platform"), resolved)
    }

    @Test
    fun `duplicate catalogue entries do not consume both candidate slots`() = runBlocking {
        val resolved = mutableListOf<String>()
        val duplicate = info("bad")
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, _ -> listOf(duplicate, duplicate, info("good")) },
            resolveSong = {
                resolved += it.id
                if (it.id == "tx_bad") "not-a-url" else URL
            },
            sources = listOf(LxSearchSource.QQ),
        )
        assertEquals("tx_good", client.next()?.song?.id)
        assertEquals(listOf("tx_bad", "tx_good"), resolved)
    }

    @Test
    fun `all configured platforms are attempted once across calls`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source -> searched += source; listOf(info(source = source)) },
            resolveSong = { URL },
            sources = listOf(LxSearchSource.QQ, LxSearchSource.QQ, LxSearchSource.KUWO,
                LxSearchSource.KUGOU, LxSearchSource.NETEASE),
        )
        assertEquals("tx", client.next()?.song?.source)
        assertEquals("kw", client.next()?.song?.source)
        assertEquals("kg", client.next()?.song?.source)
        assertEquals("wy", client.next()?.song?.source)
        repeat(3) { assertNull(client.next()) }
        assertEquals(listOf(LxSearchSource.QQ, LxSearchSource.KUWO, LxSearchSource.KUGOU, LxSearchSource.NETEASE), searched)
    }

    @Test
    fun `empty failed and mismatched searches continue through all platforms`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source ->
                searched += source
                when (source) {
                    LxSearchSource.KUGOU -> emptyList()
                    LxSearchSource.QQ -> throw IllegalStateException("fake transport failed")
                    else -> listOf(info(source = source, singer = "别人"))
                }
            },
            resolveSong = { fail("Rejected candidates must not be resolved"); URL },
        )
        assertNull(client.next())
        assertNull(client.next())
        assertEquals(listOf(LxSearchSource.KUGOU, LxSearchSource.QQ, LxSearchSource.KUWO, LxSearchSource.NETEASE), searched)
    }

    @Test
    fun `original and initially excluded platforms do not consume alternative limit`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        val exclusions = mutableSetOf("kg")
        val client = LxPlaybackFallbackClient(
            original = song(source = "tx"),
            searchSongs = { _, source -> searched += source; listOf(info(source = source)) },
            resolveSong = { URL },
            initiallyExcluded = exclusions,
        )
        exclusions.clear()
        assertEquals("kw", client.next()?.song?.source)
        assertEquals("wy", client.next()?.song?.source)
        assertEquals("qs", client.next()?.song?.source)
        assertNull(client.next())
        assertEquals(listOf(LxSearchSource.KUWO, LxSearchSource.NETEASE, LxSearchSource.QISHUI), searched)
    }

    @Test
    fun `all excluded or empty configured sources return null without transport`() = runBlocking {
        for (sources in listOf(emptyList(), listOf(LxSearchSource.QQ))) {
            val client = LxPlaybackFallbackClient(
                original = song(),
                searchSongs = { _, _ -> fail("Excluded platforms must not be searched"); emptyList() },
                resolveSong = { fail("No candidates must be resolved"); URL },
                initiallyExcluded = setOf("tx"),
                sources = sources,
            )
            assertNull(client.next())
        }
    }

    @Test
    fun `source mismatches concept candidates and blank catalogue ids are rejected`() = runBlocking {
        val resolved = mutableListOf<String>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, _ -> listOf(
                info("other", source = LxSearchSource.KUGOU),
                info("concept").copy(id = "kgc_candidate"),
                info("concept-source").copy(source = "kg_concept"),
                info("empty-id").copy(id = ""),
                info("empty-route").copy(meta = LxMusicMeta(songId = "")),
                info("concept-route").copy(meta = LxMusicMeta(songId = "kgc_candidate")),
                info("good"),
            ) },
            resolveSong = { resolved += it.id; URL },
            sources = listOf(LxSearchSource.QQ),
        )
        assertEquals("tx_good", client.next()?.song?.id)
        assertEquals(listOf("tx_good"), resolved)
    }

    @Test
    fun `only okhttp valid http and https urls are accepted`() = runBlocking {
        for (url in listOf("http://audio.example/song.mp3", URL)) {
            val client = simpleClient(resolve = { url })
            assertEquals(url, client.next()?.url)
        }
        for (url in listOf("", " ", "not-a-url", "/song.mp3", "//audio.example/song.mp3",
            "ftp://audio.example/song.mp3", "file:///song.mp3", "javascript:alert(1)",
            "https://", "https://bad host/song.mp3")) {
            assertNull(simpleClient(resolve = { url }).next())
        }
    }

    @Test
    fun `local concept radio download and non lx originals never search or resolve`() = runBlocking {
        val invalid = listOf(
            song().copy(isLocal = true),
            song().copy(localPath = ""),
            song().copy(localPath = "E:/download/song.mp3"),
            song(source = "kg_concept"),
            song(source = "kg", id = "kgc_original"),
            song(source = "kg").copy(sourceId = "kgc_original"),
            song(source = "radio-browser"),
            song(source = "qingting"),
            song(source = "download"),
            song(source = "local"),
            song(source = null),
            song(source = ""),
        )
        for (original in invalid) {
            val client = LxPlaybackFallbackClient(
                original = original,
                searchSongs = { _, _ -> fail("Forbidden originals must not be searched"); emptyList() },
                resolveSong = { fail("Forbidden originals must not be resolved"); URL },
            )
            assertNull(client.next())
        }
    }

    @Test
    fun `blank or punctuation only base title does not enter transport`() = runBlocking {
        for (title in listOf("", "  ", "!?！", "(Live)")) {
            assertNull(simpleClient(original = song(title = title), search = { _, _ ->
                fail("No usable title must not be searched"); emptyList()
            }).next())
        }
    }

    @Test
    fun `search cancellation is propagated unchanged and platform is not repeated`() = runBlocking {
        val cancellation = CancellationException("fake search cancelled")
        val searched = mutableListOf<LxSearchSource>()
        val client = simpleClient(
            search = { _, source -> searched += source; throw cancellation },
        )
        assertCancellation(cancellation) { client.next() }
        assertNull(client.next())
        assertEquals(listOf(LxSearchSource.QQ), searched)
    }

    @Test
    fun `resolve cancellation is propagated unchanged without trying another candidate`() = runBlocking {
        val cancellation = CancellationException("fake resolver cancelled")
        val resolved = mutableListOf<String>()
        val client = simpleClient(
            search = { _, _ -> listOf(info("one"), info("two")) },
            resolve = { resolved += it.id; throw cancellation },
        )
        assertCancellation(cancellation) { client.next() }
        assertNull(client.next())
        assertEquals(listOf("tx_one"), resolved)
    }

    @Test
    fun `parent cancellation cancels in flight search instead of returning null`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        var transportCancelled = false
        val client = simpleClient(search = { _, _ ->
            entered.complete(Unit)
            try { awaitCancellation() } finally { transportCancelled = true }
        })
        val job = launch {
            client.next()
            fail("Parent cancellation must propagate")
        }
        withTimeout(TEST_WATCHDOG_MS) { entered.await() }
        job.cancel()
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(transportCancelled)
    }

    @Test
    fun `search timeout cancels transport and continues with another platform`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        var transportCancelled = false
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source ->
                searched += source
                if (source == LxSearchSource.QQ) {
                    try { awaitCancellation() } finally { transportCancelled = true }
                } else listOf(info("good", source = source))
            },
            resolveSong = { URL },
            sources = listOf(LxSearchSource.QQ, LxSearchSource.KUWO),
            searchTimeoutMs = 40L,
        )
        assertEquals("kw_good", withTimeout(TEST_WATCHDOG_MS) { client.next() }?.song?.id)
        assertTrue(transportCancelled)
        assertEquals(listOf(LxSearchSource.QQ, LxSearchSource.KUWO), searched)
    }

    @Test
    fun `resolve timeout cancels first candidate and continues with second candidate`() = runBlocking {
        val resolved = mutableListOf<String>()
        var resolverCancelled = false
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, _ -> listOf(info("slow"), info("good")) },
            resolveSong = {
                resolved += it.id
                if (it.id == "tx_slow") {
                    try { awaitCancellation() } finally { resolverCancelled = true }
                } else URL
            },
            sources = listOf(LxSearchSource.QQ),
            resolveTimeoutMs = 40L,
        )
        assertEquals("tx_good", withTimeout(TEST_WATCHDOG_MS) { client.next() }?.song?.id)
        assertTrue(resolverCancelled)
        assertEquals(listOf("tx_slow", "tx_good"), resolved)
    }

    @Test
    fun `per call total timeout preserves attempted platforms for subsequent calls`() = runBlocking {
        val searched = mutableListOf<LxSearchSource>()
        var transportCancelled = false
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source ->
                searched += source
                if (source == LxSearchSource.QQ) {
                    try { awaitCancellation() } finally { transportCancelled = true }
                } else listOf(info("good", source = source))
            },
            resolveSong = { URL },
            sources = listOf(LxSearchSource.QQ, LxSearchSource.KUWO),
            searchTimeoutMs = 2_000L,
            totalTimeoutMs = 80L,
        )
        assertNull(withTimeout(TEST_WATCHDOG_MS) { client.next() })
        assertTrue(transportCancelled)
        assertEquals("kw_good", client.next()?.song?.id)
        assertNull(client.next())
        assertEquals(listOf(LxSearchSource.QQ, LxSearchSource.KUWO), searched)
    }

    @Test
    fun `outer caller timeout is not swallowed by internal timeouts`() = runBlocking {
        var cancelled = false
        val client = simpleClient(search = { _, _ ->
            try { awaitCancellation() } finally { cancelled = true }
        })
        var propagated = false
        try {
            withTimeout(40L) { client.next() }
            fail("Caller timeout must propagate")
        } catch (_: CancellationException) {
            propagated = true
        }
        assertTrue(propagated)
        assertTrue(cancelled)
    }

    @Test
    fun `concurrent next calls serialize platform ownership`() = runBlocking {
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val searched = mutableListOf<LxSearchSource>()
        val client = LxPlaybackFallbackClient(
            original = song(),
            searchSongs = { _, source -> searched += source; listOf(info(source = source)) },
            resolveSong = {
                if (it.source == "tx") {
                    entered.complete(Unit)
                    release.await()
                }
                URL
            },
            sources = listOf(LxSearchSource.QQ, LxSearchSource.KUWO),
        )
        withTimeout(TEST_WATCHDOG_MS) {
            val first = async { client.next() }
            entered.await()
            val second = async(start = CoroutineStart.UNDISPATCHED) { client.next() }
            release.complete(Unit)
            assertEquals("tx", first.await()?.song?.source)
            assertEquals("kw", second.await()?.song?.source)
        }
        assertEquals(listOf(LxSearchSource.QQ, LxSearchSource.KUWO), searched)
    }

    @Test
    fun `non positive injected timeouts are rejected`() {
        for (timeout in listOf(0L, -1L)) {
            for (kind in 0..2) {
                var rejected = false
                try {
                    LxPlaybackFallbackClient(
                        original = song(),
                        searchSongs = { _, _ -> emptyList() },
                        resolveSong = { URL },
                        searchTimeoutMs = if (kind == 0) timeout else 100L,
                        resolveTimeoutMs = if (kind == 1) timeout else 100L,
                        totalTimeoutMs = if (kind == 2) timeout else 100L,
                    )
                } catch (_: IllegalArgumentException) {
                    rejected = true
                }
                assertTrue(rejected)
            }
        }
    }

    private fun simpleClient(
        original: MediaMetadata = song(),
        search: suspend (String, LxSearchSource) -> List<LxMusicInfo> = { _, _ -> listOf(info()) },
        resolve: suspend (MediaMetadata) -> String = { URL },
    ) = LxPlaybackFallbackClient(
        original = original,
        searchSongs = search,
        resolveSong = resolve,
        sources = listOf(LxSearchSource.QQ),
    )

    private suspend fun match(original: MediaMetadata, candidates: List<LxMusicInfo>): LxPlaybackFallbackResult? =
        simpleClient(original = original, search = { _, _ -> candidates }).next()

    private suspend fun assertCancellation(expected: CancellationException, action: suspend () -> Any?) {
        try {
            action()
            fail("Cancellation must propagate")
        } catch (actual: CancellationException) {
            // 调试模式的协程堆栈恢复会复制异常；不得吞掉取消或丢弃原异常链。
            assertTrue(generateSequence<Throwable>(actual) { it.cause }.any { it === expected })
        }
    }

    private fun song(
        title: String = "巷口",
        artists: List<String> = listOf("梓渝"),
        duration: Int = 220,
        source: String? = "qs",
        id: String = "${source}_original",
    ) = MediaMetadata(
        id = id,
        title = title,
        artists = artists.map { MediaMetadata.Artist(id = null, name = it) },
        duration = duration,
        album = MediaMetadata.Album("original-album", "同名专辑"),
        genre = null,
        source = source,
        sourceId = "original-route-id",
        sourceData = "original-route-data",
    )

    private fun info(
        id: String = "candidate",
        title: String = "巷口",
        singer: String = "梓渝",
        interval: String? = "03:40",
        album: String = "同名专辑",
        source: LxSearchSource = LxSearchSource.QQ,
    ) = LxMusicInfo(
        id = "${source.sourceId}_$id",
        songmid = "mid-$id",
        name = title,
        singer = singer,
        source = source.sourceId,
        interval = interval,
        meta = LxMusicMeta(songId = "route-$id", albumName = album),
    )

    private companion object {
        const val URL = "https://audio.example/song.mp3?signature=fake"
        const val TEST_WATCHDOG_MS = 5_000L
    }
}
