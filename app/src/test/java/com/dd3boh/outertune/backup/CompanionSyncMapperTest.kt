package com.dd3boh.outertune.backup

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CompanionSyncMapperTest {
    @Test
    fun firstSyncUnionsItemsAndLaterPropagatesDeletion() {
        val bass = entry("radio:bass", "旧指纹")
        val jazz = entry("radio:jazz", "爵士")
        val first = CompanionSyncMapper.merge(listOf(bass), listOf(jazz), null)
        assertEquals(setOf("radio:bass", "radio:jazz"), first.entries.mapTo(HashSet(), SyncEntry::key))
        assertEquals(0, first.conflicts)

        val base = first.entries.associate { it.key to it.fingerprint }
        val unchanged = CompanionSyncMapper.merge(first.entries, first.entries, base)
        assertEquals(first.entries, unchanged.entries)
        assertEquals(0, unchanged.conflicts)
        val deleted = CompanionSyncMapper.merge(emptyList(), first.entries, base)
        assertTrue(deleted.entries.isEmpty())
        assertEquals(0, deleted.conflicts)
    }

    @Test
    fun keepsExistingSideWhenOneDeviceDeletesAndAnotherEdits() {
        val base = entry("radio:bass", "旧指纹")
        val edited = entry("radio:bass", "新指纹")
        val outcome = CompanionSyncMapper.merge(emptyList(), listOf(edited), mapOf(base.key to base.fingerprint))
        assertEquals(listOf(edited), outcome.entries)
        assertEquals(1, outcome.conflicts)

        val other = CompanionSyncMapper.merge(listOf(edited), emptyList(), mapOf(base.key to base.fingerprint))
        assertEquals(listOf(edited), other.entries)
        assertEquals(1, other.conflicts)
    }

    @Test
    fun doesNotTreatMissingSectionAsDeletionButPreservesUnknownItemsAndSections() {
        val raw = """
            {
              "version": 1,
              "futureRoot": true,
              "sections": {
                "futureSection": { "items": [{ "id": "keep" }] },
                "domesticRadio": { "items": [{ "id": "qtfm:42", "name": "未来电台", "country": "CN" }] }
              }
            }
        """.trimIndent()
        val parsed = CompanionSyncMapper.parseDocumentForTest(raw)
        assertNotNull(parsed)
        val current = parsed!!
        assertEquals(1, current.sectionItems(CompanionSection.DOMESTIC_RADIO)!!.size)
        assertNull(current.sectionItems(CompanionSection.ONLINE_PLAYLISTS))
        assertNull(current.sectionItems(CompanionSection.LX_SOURCES))

        val rewritten = current.withSections(
            mapOf(
                CompanionSection.LX_SOURCES to listOf(
                    buildJsonObject {
                        put("name", "音源")
                        put("script", "body")
                    },
                ),
            ),
        ).encode()
        assertTrue(rewritten.contains("futureRoot"))
        assertTrue(rewritten.contains("futureSection"))
        assertTrue(rewritten.contains("未来电台"))
    }

    @Test
    fun rejectsNewerDocumentWithoutRewritingIt() {
        val error = runCatching {
            CompanionDocument.parse("""{"version":2,"sections":{}}""")
        }.exceptionOrNull()
        assertTrue(error is IllegalStateException)
        assertTrue(error?.message.orEmpty().contains("升级"))
    }

    @Test
    fun sharesIdentityAndFingerprintFixturesWithDesktop() {
        assertEquals(
            "name:3db6effec047e2a24",
            CompanionSyncMapper.lxIdentityKey("测试音源 v1", "1", "https://example.com/a.js", "old"),
        )
        assertEquals(
            "bd2b9bd6bb729f7a3",
            CompanionSyncMapper.lxFingerprint("old"),
        )
        val record = CompanionSyncMapper.radioRecord(
            com.dd3boh.outertune.radio.RadioStation(
                stationUuid = "qtfm:42",
                name = "测试台",
                country = "cn",
            ),
        )!!
        val entry = CompanionSyncMapper.parseRadio(listOf(record)) { it == "qtfm:42" }.entries.single()
        assertEquals("cfdf021046537ef4e", entry.fingerprint)
    }

    @Test
    fun lxIdentityIgnoresRandomLocalIdAndDetectsScriptChange() {
        val first = CompanionSyncMapper.lxIdentityKey("测试音源 v1", "1", "https://example.com/a.js", "old")
        val second = CompanionSyncMapper.lxIdentityKey("测试音源", null, "https://example.com/b.js", "new")
        assertEquals(first, second)
        assertFalse(
            CompanionSyncMapper.lxFingerprint("old") == CompanionSyncMapper.lxFingerprint("new"),
        )
    }

    @Test
    fun lxUpdateUrlOnlyAcceptsHttpsWithoutCredentials() {
        val valid = buildJsonObject {
            put("name", "音源")
            put("script", "body")
            put("url", "https://example.com/a.js")
            put("addedAt", 1)
        }
        val parsed = CompanionSyncMapper.parseLxSources(listOf(valid)).entries.single()
        assertEquals("https://example.com/a.js", parsed.value["url"]?.jsonPrimitive?.content)

        for (unsafe in listOf(
            "http://example.com/a.js",
            "https://user:pass@example.com/a.js",
            "https://user@example.com/a.js",
        )) {
            val record = buildJsonObject {
                put("name", "音源")
                put("script", "body")
                put("url", unsafe)
                put("addedAt", 1)
            }
            val entry = CompanionSyncMapper.parseLxSources(listOf(record)).entries.single()
            assertFalse(unsafe, entry.value.containsKey("url"))
            assertEquals(
                unsafe,
                CompanionSyncMapper.lxIdentityKey("音源", null, null, "body"),
                entry.key,
            )
        }
    }

    @Test
    fun radioRecordsContainNoStreamUrlAndUnsupportedIdsStayOpaque() {
        val record = buildJsonObject {
            put("id", "qtfm:42")
            put("name", "测试台")
            put("country", "CN")
            put("url", "https://secret.example/live")
        }
        val parsed = CompanionSyncMapper.parseRadio(listOf(record)) { it == "qtfm:42" }
        val value = parsed.entries.single().value
        assertFalse(value.containsKey("url"))
        assertEquals("测试台", value["name"]?.jsonPrimitive?.content)

        val unsupported = buildJsonObject {
            put("id", "qtfm:999")
            put("name", "新版电台")
        }
        val opaque = CompanionSyncMapper.parseRadio(listOf(unsupported)) { it == "qtfm:42" }
        assertTrue(opaque.entries.isEmpty())
        assertEquals(listOf(unsupported), opaque.passthrough)
    }

    @Test
    fun encodedPlaylistRecordsContainOnlyPublicFavoriteFields() {
        val record = buildJsonObject {
            put("sourceId", "wy")
            put("playlistId", "123")
            put("name", "公开歌单")
            put("subtitle", "创建者")
            put("songCount", 3)
            put("bookmarkedAt", 100L)
            put("cookie", "MUSIC_U=secret")
        }
        val parsed = CompanionSyncMapper.parseOnlinePlaylists(listOf(record))
        val entry = parsed.entries.single()
        val value = entry.value
        assertTrue(value.containsKey("name"))
        assertFalse(value.containsKey("cookie"))
    }

    private fun entry(key: String, fingerprint: String) = SyncEntry(
        key = key,
        fingerprint = fingerprint,
        value = buildJsonObject { put("id", key) },
    )
}

private fun CompanionSyncMapper.parseDocumentForTest(raw: String): CompanionDocument? =
    CompanionDocument.parse(raw)
