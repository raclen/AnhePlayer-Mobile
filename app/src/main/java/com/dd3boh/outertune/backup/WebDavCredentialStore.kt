package com.dd3boh.outertune.backup

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.dd3boh.outertune.utils.AppLogManager
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@Serializable
enum class SyncDirection {
    PUSH,
    PULL,
    MERGE,
    NOOP,
}

@Serializable
data class WebDavSyncMeta(
    val serverKey: String = "",
    val lastSyncHash: String? = null,
    val lastSyncAt: Long? = null,
    val lastDirection: SyncDirection? = null,
    // 扩展同步文件各分区上次成功同步的 条目标识 -> 内容指纹，不保存脚本正文。
    val sectionBases: Map<String, Map<String, String>> = emptyMap(),
)

internal class WebDavCredentialStore(context: Context) {
    private val securePrefs = context.getSharedPreferences("webdav_secure", Context.MODE_PRIVATE)
    private val metaPrefs = context.getSharedPreferences("webdav_sync_meta", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val keyAlias = "anhe.webdav.password.v1"

    private fun secretKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(keyAlias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(
                KeyGenParameterSpec.Builder(
                    keyAlias,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build(),
            )
        }.generateKey()
    }

    @Synchronized
    fun readPassword(): String {
        val encoded = securePrefs.getString(KEY_PASSWORD, null) ?: return ""
        return try {
            val bytes = Base64.decode(encoded, Base64.NO_WRAP)
            require(bytes.size > 12)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
            cipher.doFinal(bytes.copyOfRange(12, bytes.size)).toString(Charsets.UTF_8)
        } catch (e: Exception) {
            AppLogManager.w(TAG, "WebDAV 密码解密失败，已清除本地密文", e)
            securePrefs.edit().remove(KEY_PASSWORD).apply()
            ""
        }
    }

    @Synchronized
    fun writePassword(password: String) {
        if (password.isEmpty()) {
            securePrefs.edit().remove(KEY_PASSWORD).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val bytes = cipher.iv + cipher.doFinal(password.toByteArray(Charsets.UTF_8))
        val encoded = Base64.encodeToString(bytes, Base64.NO_WRAP)
        check(securePrefs.edit().putString(KEY_PASSWORD, encoded).commit()) { "WebDAV 密码保存失败" }
    }

    @Synchronized
    fun readSyncMeta(): WebDavSyncMeta? {
        val raw = metaPrefs.getString(KEY_META, null) ?: return null
        return runCatching { json.decodeFromString<WebDavSyncMeta>(raw) }.getOrNull()
    }

    @Synchronized
    fun writeSyncMeta(meta: WebDavSyncMeta) {
        metaPrefs.edit().putString(KEY_META, json.encodeToString(meta)).apply()
    }

    private companion object {
        const val TAG = "WebDavCredentialStore"
        const val KEY_PASSWORD = "password"
        const val KEY_META = "meta"
    }
}
