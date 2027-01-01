package com.dd3boh.outertune.viewmodels

import com.dd3boh.outertune.source.lx.LxSearchSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ToplistSourceSelectionTest {
    private val sources = listOf(LxSearchSource.KUGOU, LxSearchSource.NETEASE, LxSearchSource.QQ)

    @Test
    fun `restores preferred supported source`() {
        assertEquals(LxSearchSource.NETEASE, resolveToplistSource("wy", sources))
    }

    @Test
    fun `falls back to first source when preference is missing or no longer supported`() {
        assertEquals(LxSearchSource.KUGOU, resolveToplistSource(null, sources))
        assertEquals(LxSearchSource.KUGOU, resolveToplistSource("kw", sources))
    }

    @Test
    fun `returns null when no sources are available`() {
        assertNull(resolveToplistSource("wy", emptyList()))
    }
}
