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
    private val qingtingId = Regex("qtfm:[1-9][0-9]{0,17}")
    fun isStationId(id: String): Boolean = namespacedId.matches(id) || qingtingId.matches(id) || presets.any { it.station.stationUuid == id }
    fun neteaseId(id: String): String? = id.takeIf(namespacedId::matches)?.substringAfter(':')
    fun presetStream(id: String): String? = presets.firstOrNull { it.station.stationUuid == id }?.url
    fun qingtingStream(id: String): String? = id.takeIf(qingtingId::matches)?.substringAfter(':')
        ?.let { "https://lhttp.qtfm.cn/live/$it/64k.mp3" }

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

    private data class NetworkStation(val station: RadioStation, val category: RadioCategory)

    private fun networkStation(id: Long, name: String, category: RadioCategory = RadioCategory.MUSIC) =
        NetworkStation(RadioStation("qtfm:$id", name, country = NETWORK_REGION, countryCode = "CN",
            requiresStreamLookup = true), category)

    // 蜻蜓 FM 407 专区完整快照，与 iOS 保持同序；直播是否可用在播放时判断。
    private val networkDirectory = listOf(
        networkStation(20500149, "两广之声音乐台"),
        networkStation(4804, "怀集音乐之声"),
        networkStation(4915, "清晨音乐台"),
        networkStation(15318569, "AsiaFM 亚洲粤语台"),
        networkStation(20500172, "国际新闻", RadioCategory.GENERAL),
        networkStation(20500150, "顺德音乐之声"),
        networkStation(5022107, "动听音乐台"),
        networkStation(15318341, "AsiaFM HD音乐台"),
        networkStation(20210755, "星河音乐"),
        networkStation(5021912, "AsiaFM 亚洲经典台"),
        networkStation(20071, "AsiaFM 亚洲天空台"),
        networkStation(20500187, "云梦音乐台"),
        networkStation(5022405, "AsiaFM 亚洲音乐台"),
        networkStation(20500215, "891线上音乐台"),
        networkStation(20500169, "新闻听天下", RadioCategory.GENERAL),
        networkStation(20500170, "海上财经", RadioCategory.ECONOMY),
        networkStation(20500208, "AsiaFM 亚洲热歌台"),
        networkStation(5022379, "西江之声", RadioCategory.GENERAL),
        networkStation(20026, "郁南音乐台"),
        networkStation(20500153, "CityFM城市音乐台"),
    )

    fun networkStations(category: RadioCategory? = null): List<RadioStation> =
        networkDirectory.filter { category == null || it.category == category }.map(NetworkStation::station)

    fun onlineDirectoryId(categoryId: Int, region: String, favorites: Boolean): Int? = categoryId.takeIf {
        !favorites && region != "央广" && region != NETWORK_REGION && RadioCategory.usesOnlineDirectory(it)
    }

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
