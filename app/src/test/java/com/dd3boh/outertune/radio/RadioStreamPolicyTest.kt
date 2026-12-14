package com.dd3boh.outertune.radio

import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class RadioStreamPolicyTest {
    @Test
    fun streamTheWorldUsesTheEntryInsteadOfAnOldResolvedNode() {
        val station = RadioStation(
            stationUuid = "8153ae5a-0cb6-4ed2-b54d-6e24ca5be5b6",
            name = "LOVE 972",
            url = "https://playerservices.streamtheworld.com/api/livestream-redirect/LOVE972FM_PREM.aac",
            urlResolved = "https://28333.live.streamtheworld.com/LOVE972FM_PREM.aac",
        )
        val prepared = RadioStreamPolicy.prepareGlobalStation(station)
        assertEquals(station.url, prepared.playUrl)
        assertEquals(station.stationUuid, prepared.stationUuid)
        assertEquals(station.name, prepared.name)
        assertEquals(station.urlResolved, station.playUrl)
    }

    @Test
    fun unrelatedOrMissingEntryDoesNotReplaceAResolvedStream() {
        for (entry in listOf("", "https://station.example/live.pls",
            "https://playerservices.streamtheworld.com.example/api/livestream-redirect/LOVE972.aac",
            "https://playerservices.streamtheworld.com/other/LOVE972.aac")) {
            val station = RadioStation(url = entry, urlResolved = "https://station.example/live.aac")
            assertSame(station, RadioStreamPolicy.prepareGlobalStation(station))
        }
    }

    @Test
    fun redirectsAllowHttpToHttpsButRejectDowngradeAfterUpgrade() {
        val state = RadioRedirectState(false)
        RadioStreamPolicy.checkRequest("http://station.example/entry".toHttpUrl(), state)
        assertFalse(state.reachedHttps)
        RadioStreamPolicy.checkRequest("https://station.example/live".toHttpUrl(), state)
        assertTrue(state.reachedHttps)
        RadioStreamPolicy.checkRequest("https://other.example/live".toHttpUrl(), state)
        assertTrue(runCatching {
            RadioStreamPolicy.checkRequest("http://other.example/live".toHttpUrl(), state)
        }.exceptionOrNull() is IOException)
    }

    @Test
    fun redirectStateDoesNotLeakToAnotherPlaybackRequest() {
        val secure = RadioRedirectState(true)
        val plain = RadioRedirectState(false)
        assertTrue(runCatching {
            RadioStreamPolicy.checkRequest("http://station.example/live".toHttpUrl(), secure)
        }.exceptionOrNull() is IOException)
        RadioStreamPolicy.checkRequest("http://station.example/live".toHttpUrl(), plain)
        assertFalse(plain.reachedHttps)
    }

    @Test
    fun regionRestrictionReplacementIsNotTreatedAsLiveAudio() {
        val url = "https://28303.mc.tritondigital.com/media-session/clips/Geoblock_replacement_audio_for_US_market.mp3".toHttpUrl()
        assertTrue(runCatching {
            RadioStreamPolicy.checkRequest(url, RadioRedirectState(true))
        }.exceptionOrNull() is RadioRegionBlockedException)
        assertTrue(runCatching {
            RadioStreamPolicy.checkRequest(url.newBuilder().scheme("http").build(), RadioRedirectState(true))
        }.exceptionOrNull() is RadioRegionBlockedException)
        RadioStreamPolicy.checkRequest("https://28333.live.streamtheworld.com/LOVE972FM_PREM.aac".toHttpUrl(), RadioRedirectState(true))
        RadioStreamPolicy.checkRequest("https://unrelated.example/Geoblock_replacement_audio.mp3".toHttpUrl(), RadioRedirectState(true))
    }

    @Test
    fun wrappedRestrictionsHaveSpecificMessagesAndNetworkFailuresStillUseNormalRetry() {
        assertTrue(checkNotNull(RadioStreamPolicy.restrictionMessage(IOException(RadioRegionBlockedException())))
            .contains("限制当前网络出口所在地区"))
        assertTrue(checkNotNull(RadioStreamPolicy.restrictionMessage(IOException(RadioInsecureRedirectException())))
            .contains("不安全的直播跳转"))
        assertNull(RadioStreamPolicy.restrictionMessage(IOException("Connection timed out")))
    }
}
