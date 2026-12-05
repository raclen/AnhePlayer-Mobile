package com.dd3boh.outertune.radio

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

internal enum class RadioCategory(val id: Int, val label: String) {
    MUSIC(1, "音乐台"), TRAFFIC(3, "交通台"), ECONOMY(4, "经济台"), ARTS(5, "文艺台"),
    CITY(6, "都市台"), SPORTS(7, "体育台"), BILINGUAL(8, "双语台"), GENERAL(9, "综合台"),
    LIFE(10, "生活台"), TRAVEL(11, "旅游台"), FOLK(12, "曲艺台"), DIALECT(-1, "方言台"), NEWS(2, "资讯台");

    companion object {
        fun fromId(id: Int) = entries.firstOrNull { it.id == id }
        // 网易公开目录的方言分类缺失，双语分类暂时回传全量，不能把普通频道误列进去。
        fun usesOnlineDirectory(id: Int) = id == 0 || fromId(id)?.let { it != DIALECT && it != BILINGUAL } == true
    }
}

internal object DomesticRadioCatalog {
    const val NETWORK_REGION = "网络台"
    val regions = listOf("全国", "央广", "北京", "天津", "河北", "山西", "内蒙古", "辽宁", "吉林", "黑龙江",
        "上海", "江苏", "浙江", "安徽", "福建", "江西", "山东", "河南", "湖北", "湖南", "广东", "广西",
        "海南", "重庆", "四川", "贵州", "云南", "西藏", "陕西", "甘肃", "青海", "宁夏", "新疆", NETWORK_REGION)

    private data class Preset(val station: RadioStation, val url: String, val categories: Set<RadioCategory>)

    private fun preset(id: String, name: String, region: String, url: String, vararg categories: RadioCategory) =
        Preset(RadioStation("cn:$id", name, country = region, countryCode = "CN", requiresStreamLookup = true),
            url, categories.toSet())

    private val presets = listOf(
        preset("cnr-news", "中国之声", "央广", "https://ngcdn001.cnr.cn/live/zgzs/index.m3u8", RadioCategory.NEWS),
        preset("cnr-music", "音乐之声", "央广", "https://ngcdn001.cnr.cn/live/yyzs/index.m3u8", RadioCategory.MUSIC),
        preset("gd-music", "广东音乐之声", "广东", "https://lhttp.qtfm.cn/live/1260/64k.mp3", RadioCategory.MUSIC),
        preset("gd-pearl", "广东珠江经济台", "广东", "https://lhttp.qtfm.cn/live/1259/64k.mp3", RadioCategory.ECONOMY, RadioCategory.DIALECT),
        preset("xm-asia-music", "AsiaFM亚洲音乐台", NETWORK_REGION, "https://live.xmcdn.com/live/764/64.m3u8", RadioCategory.MUSIC),
    )

    private val namespacedId = Regex("wyfm:[1-9][0-9]{0,17}")
    fun isStationId(id: String): Boolean = namespacedId.matches(id) || presets.any { it.station.stationUuid == id }
    fun neteaseId(id: String): String? = id.takeIf(namespacedId::matches)?.substringAfter(':')
    fun presetStream(id: String): String? = presets.firstOrNull { it.station.stationUuid == id }?.url

    fun snapshot(station: RadioStation) = RadioStation(station.stationUuid, station.displayTitle.take(160),
        country = station.country?.takeIf { it in regions }, countryCode = "CN", requiresStreamLookup = true)

    /** 只兼容已保存地址的旧国内收藏，不再向全球目录解析 UUID。 */
    fun canPlay(station: RadioStation): Boolean {
        if (isStationId(station.stationUuid)) return station.canAttemptPlayback
        if (station.countryCode?.uppercase() !in setOf("CN", "HK", "MO", "TW")) return false
        val url = station.playUrl.toHttpUrlOrNull() ?: return false
        return url.isHttps && url.username.isEmpty() && url.password.isEmpty()
    }

    private val shanghaiMusic = RadioStation("wyfm:7", "上海动感101", country = "上海",
        countryCode = "CN", requiresStreamLookup = true)

    val featured = listOf(presets[0].station, presets[1].station, shanghaiMusic, presets[2].station)

    fun list(category: RadioCategory?, online: List<RadioStation>): List<RadioStation> {
        val known = presets.filter { category == null || category in it.categories }.map { it.station }
        val supplement = if (category == null || category == RadioCategory.MUSIC) listOf(shanghaiMusic) else emptyList()
        return (known + online + supplement).distinctBy(RadioStation::stationUuid)
            .distinctBy { it.country to it.displayTitle.filterNot(Char::isWhitespace) }
    }

    fun filter(stations: List<RadioStation>, region: String, query: String): List<RadioStation> {
        val term = query.trim().take(120).filterNot(Char::isWhitespace)
        return stations.filter { station ->
            (region == regions.first() || station.country == region) &&
                station.displayTitle.filterNot(Char::isWhitespace).contains(term, ignoreCase = true)
        }
    }
}
