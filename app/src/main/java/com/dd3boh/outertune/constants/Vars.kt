package com.dd3boh.outertune.constants

import android.os.Build
import com.dd3boh.outertune.BuildConfig

/**
 * Feature flags
 */

const val ENABLE_FFMETADATAEX = BuildConfig.FLAVOR == "full"


/**
 * Extra configuration
 */

// maximum concurrent image resolution jobs
const val MAX_COIL_JOBS = 16

// maximum concurrent download jobs allowed
const val MAX_DL_JOBS = 5

// maximum concurrent scanner jobs allowed
const val MAX_LM_SCANNER_JOBS = 7 // 1 dispatcher + 6 workers

// maximum concurrent background database jobs allowed
const val MAX_SYNC_JOBS = 3


/**
 * Constants
 */

/**
 * The minimum amount of time the automatic scanner in between successful auto scanner runs
 */
const val AUTO_SCAN_COOLDOWN = 39600000L // 11 hours

/**
 * The minimum amount of time the automatic scanner in between auto scanner runs, regardless of failure or success.
 * This value should always be less than AUTO_SCAN_COOLDOWN
 */
const val AUTO_SCAN_SOFT_COOLDOWN = 7200000L // 2 hours
const val LYRIC_FETCH_TIMEOUT = 60000L
const val SNACKBAR_VERY_SHORT = 2000L

/**
 * 5: pre 0.10.0-rc1
 * 6: 0.10.0-rc1 +
 */
const val OOBE_VERSION = 5

const val SCANNER_OWNER_LM = 1

const val MAX_PLAYER_CONSECUTIVE_ERR = 3

/**
 * Misc weird constants
 */

val DEFAULT_PLAYER_BACKGROUND =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PlayerBackgroundStyle.BLUR else PlayerBackgroundStyle.GRADIENT

/** 自定义背景图的默认不透明度，过高会压低歌词与按钮的可读性。 */
const val DEFAULT_CUSTOM_BACKGROUND_OPACITY = 0.35f
const val MIN_CUSTOM_BACKGROUND_OPACITY = 0.2f
const val MAX_CUSTOM_BACKGROUND_OPACITY = 0.8f

val scannerWhitelistExts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
    // WMA 在 SAF 里常被标成 application/octet-stream，靠扩展名补进扫描候选。
    listOf("wma", "dsf", "dff", "xm", "mod", "tta", "ape", "wv")
} else {
    listOf("wma", "opus", "dsf", "dff", "xm", "mod", "tta", "ape", "wv")
}

// true will not use multithreading for scanner
const val SYNC_SCANNER = false

// enable verbose debugging details for scanner
const val SCANNER_DEBUG = false

// enable verbose debugging details for extractor
const val EXTRACTOR_DEBUG = false

// enable printing of *ALL* data that extractor reads
const val DEBUG_SAVE_OUTPUT = false // ignored (will be false) when EXTRACTOR_DEBUG IS false

const val QUEUE_DEBUG = false
