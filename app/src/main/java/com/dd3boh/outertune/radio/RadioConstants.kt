package com.dd3boh.outertune.radio

import java.util.Locale

internal enum class RadioMode(val key: String, val label: String) {
    DOMESTIC("domestic", "国内精选"),
    INTERNATIONAL("international", "全球电台");

    companion object {
        fun fromKey(value: String?): RadioMode =
            entries.firstOrNull { it.key == value } ?: DOMESTIC
    }
}

internal data class RadioGenreFilter(
    val label: String,
    val tag: String?,
)

internal object RadioConstants {
    const val DEFAULT_BITRATE = "all"
    const val DEFAULT_COUNTRY = "CN"
    const val DEFAULT_LANGUAGE = "chinese"
    const val DEFAULT_GENRE_TAG = "pop"
    const val RECENT_CARD_LIMIT = 4

    val GENRE_FILTERS = listOf(
        RadioGenreFilter("流行", DEFAULT_GENRE_TAG),
        RadioGenreFilter("新闻谈话", "news"),
        RadioGenreFilter("摇滚", "rock"),
        RadioGenreFilter("电子", "electronic"),
        RadioGenreFilter("地方特色", "world"),
        RadioGenreFilter("宗教", "religious"),
        RadioGenreFilter("古典", "classical"),
        RadioGenreFilter("爵士蓝调", "jazz"),
        RadioGenreFilter("乡村民谣", "country"),
        RadioGenreFilter("嘻哈", "hip hop"),
        RadioGenreFilter("综合", "mixed"),
        RadioGenreFilter("全部", null),
    )

    val BITRATE_OPTIONS = listOf(
        "all" to "全部",
        "128" to "≥ 128 kbps",
        "192" to "≥ 192 kbps",
        "320" to "320 kbps",
    )

    val COUNTRY_OPTIONS = listOf(
        "" to "全部国家和地区",
        "CN" to "中国 (CN)",
        "HK" to "中国香港 (HK)",
        "MO" to "中国澳门 (MO)",
        "TW" to "中国台湾 (TW)",
        "US" to "美国 (US)",
        "GB" to "英国 (GB)",
        "JP" to "日本 (JP)",
        "KR" to "韩国 (KR)",
        "DE" to "德国 (DE)",
        "FR" to "法国 (FR)",
        "CA" to "加拿大 (CA)",
        "AU" to "澳大利亚 (AU)",
        "RU" to "俄罗斯 (RU)",
        "SG" to "新加坡 (SG)",
        "MY" to "马来西亚 (MY)",
        "TH" to "泰国 (TH)",
        "ES" to "西班牙 (ES)",
        "IT" to "意大利 (IT)",
        "NL" to "荷兰 (NL)",
        "SE" to "瑞典 (SE)",
        "CH" to "瑞士 (CH)",
        "BR" to "巴西 (BR)",
        "IN" to "印度 (IN)",
    )

    val LANGUAGE_OPTIONS = listOf(
        "" to "全部语言",
        "chinese" to "中文",
        "mandarin" to "普通话",
        "cantonese" to "粤语",
        "english" to "英语",
        "japanese" to "日语",
        "korean" to "韩语",
        "french" to "法语",
        "german" to "德语",
        "spanish" to "西班牙语",
        "russian" to "俄语",
        "italian" to "意大利语",
        "portuguese" to "葡萄牙语",
        "arabic" to "阿拉伯语",
        "thai" to "泰语",
    )

    private val regionOverrides = mapOf(
        "HK" to "中国香港",
        "MO" to "中国澳门",
        "TW" to "中国台湾",
    )

    private val languageCnMap = mapOf(
        "english" to "英语",
        "american english" to "美式英语",
        "british english" to "英式英语",
        "spanish" to "西班牙语",
        "german" to "德语",
        "french" to "法语",
        "chinese" to "中文",
        "mandarin" to "普通话",
        "cantonese" to "粤语",
        "russian" to "俄语",
        "italian" to "意大利语",
        "greek" to "希腊语",
        "dutch" to "荷兰语",
        "portuguese" to "葡萄牙语",
        "brazilian portuguese" to "巴西葡萄牙语",
        "polish" to "波兰语",
        "arabic" to "阿拉伯语",
        "hindi" to "印地语",
        "romanian" to "罗马尼亚语",
        "turkish" to "土耳其语",
        "serbian" to "塞尔维亚语",
        "hungarian" to "匈牙利语",
        "ukrainian" to "乌克兰语",
        "indonesian" to "印度尼西亚语",
        "japanese" to "日语",
        "korean" to "韩语",
        "swedish" to "瑞典语",
        "vietnamese" to "越南语",
        "thai" to "泰语",
        "persian" to "波斯语",
        "hebrew" to "希伯来语",
        "danish" to "丹麦语",
        "finnish" to "芬兰语",
        "norwegian" to "挪威语",
        "malay" to "马来语",
        "hokkien" to "闽南语",
    )

    fun normalizeCountryCode(value: String?): String {
        val code = value?.trim()?.uppercase(Locale.US).orEmpty()
        return if (Regex("[A-Z]{2}").matches(code)) code else ""
    }

    fun normalizeLanguage(value: String?): String = value?.trim()?.lowercase(Locale.US).orEmpty()

    fun normalizeBitrate(value: String?): String =
        if (BITRATE_OPTIONS.any { it.first == value }) value!! else DEFAULT_BITRATE

    fun getCountryOptionLabel(code: String?): String {
        val normalized = normalizeCountryCode(code)
        if (normalized.isEmpty()) return "全部国家和地区"
        return COUNTRY_OPTIONS.firstOrNull { it.first == normalized }?.second
            ?: formatCountryName(normalized, normalized)
    }

    fun getLanguageOptionLabel(lang: String?): String {
        val normalized = normalizeLanguage(lang)
        if (normalized.isEmpty()) return "全部语言"
        return LANGUAGE_OPTIONS.firstOrNull { it.first == normalized }?.second
            ?: formatLanguageName(normalized)
    }

    fun getBitrateLabel(key: String?): String =
        BITRATE_OPTIONS.firstOrNull { it.first == key }?.second ?: "全部"

    fun getBitrateRange(key: String?): Pair<Int?, Int?> = when (key) {
        "128" -> 128 to null
        "192" -> 192 to null
        "320" -> 320 to 320
        else -> null to null
    }

    fun formatCountryName(countryCode: String?, rawCountry: String? = null): String {
        val code = normalizeCountryCode(countryCode)
        if (code.isNotEmpty()) {
            regionOverrides[code]?.let { return it }
            val localized = Locale.Builder().setRegion(code).build().getDisplayCountry(Locale.SIMPLIFIED_CHINESE)
            if (localized.isNotBlank() && !localized.equals(code, ignoreCase = true)) {
                return localized
            }
        }
        return rawCountry?.trim()?.takeIf { it.isNotBlank() } ?: code
    }

    fun formatLanguageName(rawLanguage: String?): String {
        val raw = rawLanguage?.trim().orEmpty()
        if (raw.isEmpty()) return ""
        return raw.split(",")
            .mapNotNull { part ->
                val cleaned = part.trim()
                if (cleaned.isEmpty()) null
                else languageCnMap[cleaned.lowercase(Locale.US)] ?: cleaned
            }
            .distinct()
            .take(2)
            .joinToString(" / ")
    }

    /** 仅展示国家与语言（不显示码率）。 */
    fun formatGlobalSubtitle(station: RadioStation): String {
        val country = formatCountryName(station.countryCode, station.country)
        val language = formatLanguageName(station.language)
        return listOf(country, language).filter { it.isNotBlank() }.joinToString(" · ")
    }
}
