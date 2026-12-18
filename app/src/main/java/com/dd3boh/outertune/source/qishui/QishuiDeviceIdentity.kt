package com.dd3boh.outertune.source.qishui

import android.content.SharedPreferences
import java.security.SecureRandom

/**
 * 汽水 passport 的登录设备身份。
 *
 * 服务端会按 device_id 做风控：身份持续复用后才会补发 odin_tt，每次登录都换新身份
 * 容易被限流成 error_code=7。因此身份写入账号偏好长期保存，退出登录也不清除。
 */
internal data class QishuiDeviceIdentity(
    val deviceId: String,
    val installId: String,
) {
    companion object {
        private const val KEY_DEVICE = "passport_device_id"
        private const val KEY_INSTALL = "passport_install_id"
        private const val KEY_CAR_DEVICE = "car_device_id"
        private val DEVICE_PATTERN = Regex("[1-9][0-9]{15}")
        private val INSTALL_PATTERN = Regex("[1-9][0-9]{14}")
        private val CAR_DEVICE_PATTERN = Regex("[1-9][0-9]{18}")

        fun load(prefs: SharedPreferences): QishuiDeviceIdentity {
            val device = prefs.getString(KEY_DEVICE, null)?.takeIf(DEVICE_PATTERN::matches)
            val install = prefs.getString(KEY_INSTALL, null)?.takeIf(INSTALL_PATTERN::matches)
            if (device != null && install != null) return QishuiDeviceIdentity(device, install)
            val generated = random()
            prefs.edit()
                .putString(KEY_DEVICE, generated.deviceId)
                .putString(KEY_INSTALL, generated.installId)
                .apply()
            return generated
        }

        fun random(): QishuiDeviceIdentity = QishuiDeviceIdentity(
            deviceId = randomDigits(16),
            installId = randomDigits(15),
        )

        /**
         * 车机开放平台的 19 位 device_id：服务端按它做设备级限流与凭据绑定，
         * 必须跨登录、跨启动复用。由 [QishuiAccountStore] 注入账号偏好。
         */
        @Volatile
        private var carPrefs: SharedPreferences? = null

        // 账号偏好未注入时先在进程内复用，避免公共目录与账号票据换用不同设备身份。
        @Volatile
        private var carFallbackId: String? = null

        internal fun bindCarPrefs(prefs: SharedPreferences) {
            carPrefs = prefs
            val stored = prefs.getString(KEY_CAR_DEVICE, null)?.takeIf(CAR_DEVICE_PATTERN::matches)
            if (stored != null) {
                carFallbackId = stored
            } else {
                carFallbackId?.let { prefs.edit().putString(KEY_CAR_DEVICE, it).apply() }
            }
        }

        fun carDeviceId(prefs: SharedPreferences? = carPrefs): String {
            prefs?.getString(KEY_CAR_DEVICE, null)?.takeIf(CAR_DEVICE_PATTERN::matches)?.let {
                carFallbackId = it
                return it
            }
            val generated = carFallbackId ?: buildString(19) {
                val random = SecureRandom()
                append(random.nextInt(9) + 1)
                repeat(18) { append(random.nextInt(10)) }
            }.also { carFallbackId = it }
            prefs?.edit()?.putString(KEY_CAR_DEVICE, generated)?.apply()
            return generated
        }

        /** 首位非 0 的纯数字编号，与官方 PC 客户端形态一致。 */
        private fun randomDigits(length: Int): String {
            val random = SecureRandom()
            return buildString(length) {
                append(random.nextInt(9) + 1)
                repeat(length - 1) { append(random.nextInt(10)) }
            }
        }
    }
}
