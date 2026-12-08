package com.dd3boh.outertune.source.lx

import kotlinx.serialization.json.JsonObject
import okio.ByteString.Companion.decodeBase64
import okio.ByteString.Companion.toByteString
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

/**
 * 酷我 wbd 榜单接口的 AES-128-ECB 参数签名与响应解密。
 *
 * 与桌面端 lxSandboxCore.ts 保持同一套协议：请求体加密后拼 `data/time/appId/sign`，
 * 响应是 URL 编码的 Base64 密文，解密后只取其中的 JSON 部分。
 */
internal object KuwoWbdCrypto {
    private const val APP_ID = "y67sprxhhpws"
    private val KEY = "7057273dc7fa29bf39442d72dd5e8ce4"
        .chunked(2)
        .map { it.toInt(16).toByte() }
        .toByteArray()

    fun encodeQuery(body: JsonObject, now: Long = System.currentTimeMillis()): String {
        val encrypted = encrypt(body.toString())
        val sign = md5("$APP_ID$encrypted$now").uppercase()
        return "data=${URLEncoder.encode(encrypted, "UTF-8")}&time=$now&appId=$APP_ID&sign=$sign"
    }

    fun decode(raw: String): JsonObject {
        val trimmed = raw.trim()
        val encoded = if ('%' in trimmed) URLDecoder.decode(trimmed, "UTF-8") else trimmed
        val decrypted = String(decrypt(encoded), Charsets.UTF_8)
        val start = decrypted.indexOf('{')
        val end = decrypted.lastIndexOf('}')
        if (start < 0 || end <= start) throw IllegalStateException("酷我榜单响应解密失败")
        return lxJson.parseToJsonElement(decrypted.substring(start, end + 1)) as? JsonObject
            ?: throw IllegalStateException("酷我榜单响应格式不正确")
    }

    internal fun encrypt(json: String): String =
        aes(Cipher.ENCRYPT_MODE, json.toByteArray(Charsets.UTF_8)).toByteString().base64()

    private fun decrypt(encoded: String): ByteArray =
        aes(
            Cipher.DECRYPT_MODE,
            requireNotNull(encoded.decodeBase64()) { "酷我榜单响应不是有效的 Base64" }.toByteArray(),
        )

    private fun aes(mode: Int, input: ByteArray): ByteArray =
        Cipher.getInstance("AES/ECB/PKCS5Padding").run {
            init(mode, SecretKeySpec(KEY, "AES"))
            doFinal(input)
        }

    private fun md5(value: String): String =
        MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
}
