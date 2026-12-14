package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.source.lx.LxRecommendTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RecommendTagHistoryTest {
    @Test
    fun `record deduplicates, promotes newest, isolates sources, and caps max entries`() {
        var encoded: String? = null
        encoded = RecommendTagHistory.record(encoded, "kw", DEFAULT_RECOMMEND_TAG)
        assertEquals(emptyList<LxRecommendTag>(), RecommendTagHistory.restore(encoded, "kw"))

        for (i in 1..15) {
            encoded = RecommendTagHistory.record(encoded, "kw", LxRecommendTag(id = "id_$i", name = "标签$i"))
        }
        val kwList = RecommendTagHistory.restore(encoded, "kw")
        assertEquals(RecommendTagHistory.MAX_ENTRIES, kwList.size)
        assertEquals("id_15", kwList.first().id)

        encoded = RecommendTagHistory.record(encoded, "kw", LxRecommendTag(id = "id_10", name = "标签10"))
        val promoted = RecommendTagHistory.restore(encoded, "kw")
        assertEquals(RecommendTagHistory.MAX_ENTRIES, promoted.size)
        assertEquals("id_10", promoted.first().id)

        encoded = RecommendTagHistory.record(encoded, "wy", LxRecommendTag(id = "acg", name = "ACG"))
        assertEquals(listOf(LxRecommendTag(id = "acg", name = "ACG")), RecommendTagHistory.restore(encoded, "wy"))
        assertEquals("id_10", RecommendTagHistory.restore(encoded, "kw").first().id)

        encoded = RecommendTagHistory.clear(encoded, "kw")
        assertEquals(emptyList<LxRecommendTag>(), RecommendTagHistory.restore(encoded, "kw"))
        assertEquals(listOf(LxRecommendTag(id = "acg", name = "ACG")), RecommendTagHistory.restore(encoded, "wy"))

        assertNull(RecommendTagHistory.clear(encoded, "wy"))
    }

    @Test
    fun `restore ignores malformed json safely`() {
        assertEquals(emptyList<LxRecommendTag>(), RecommendTagHistory.restore("{bad json", "kw"))
    }
}
