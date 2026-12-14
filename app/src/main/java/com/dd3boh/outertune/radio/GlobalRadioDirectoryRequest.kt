package com.dd3boh.outertune.radio

import okhttp3.HttpUrl

internal data class GlobalRadioDirectoryRequest private constructor(
    val countryCode: String,
    val genreTag: String?,
    val query: String,
) {
    fun stationSearchUrl(offset: Int = 0): HttpUrl = RadioBrowserClient.stationSearchUrl(
        countryCode = countryCode,
        tag = genreTag,
        query = query,
        offset = offset,
    )

    suspend fun fetchPage(offset: Int = 0): RadioStationPage = RadioBrowserClient.fetchStations(
        countryCode = countryCode,
        tag = genreTag,
        query = query,
        offset = offset,
    )

    companion object {
        fun create(countryCode: String, genreTag: String? = null, query: String = ""): GlobalRadioDirectoryRequest {
            val term = query.trim().take(120)
            // 搜索只按所选国家与名称查询，不继承流派、语言或码率偏好。
            val tag = genreTag?.takeIf { term.isEmpty() && RadioConstants.GENRE_FILTERS.any { genre -> genre.tag == it } }
            return GlobalRadioDirectoryRequest(RadioConstants.normalizeCountryCode(countryCode), tag, term)
        }
    }
}
