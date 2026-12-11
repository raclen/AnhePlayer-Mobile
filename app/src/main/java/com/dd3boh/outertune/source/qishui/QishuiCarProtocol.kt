package com.dd3boh.outertune.source.qishui

import android.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.PKCS8EncodedKeySpec

/**
 * 汽水车机开放平台（/api/luna/v1/platform）的设备身份、二维码授权与 ticket-guard 凭据。
 *
 * 常量与字段形状照 GSQZ/qishui-music-api 与 Folia 车机桥移植；上游认的是这一整套
 * app_id / channel / device_* 组合。扫码走抖音开放平台 OAuth（aid=1128），
 * 授权码依次换 access_code 与 ticket-guard 凭据，之后账号接口带 ticket 请求。
 */
internal object QishuiCarProtocol {
    const val CLIENT_KEY = "aw4bbxfujo741d09"
    private const val AID = "1128"
    private const val CAR_AID = "765213"
    private const val SDK_AID = "753999"
    private const val OPEN_HOST = "https://open.qishui.com"
    private const val DOUYIN_HOST = "https://open.douyin.com"
    private const val PREFIX = "/api/luna/v1/platform"
    const val USER_AGENT = "LunaOpenSDK/1.0.10"
    private const val SCOPE =
        "user_info,luna.openapi.platform.interaction,luna.openapi.platform.me_tab,luna.commerce.openapi_platform.vip_info"
    private const val CUSTOMIZE_PARAMS = """{"source":"pc_auth","not_skip_confirm":"true"}"""
    private const val SIGNATURE = "cf9024ea72d9c71813238b13ea107a3d"

    /** md5("com.luna.music.car")，汽水车机 App 的固定应用标识。 */
    internal val appIdentity: String = md5Hex("com.luna.music.car")

    internal fun qrParams(): Map<String, String> = linkedMapOf(
        "aid" to AID,
        "client_key" to CLIENT_KEY,
        "scope" to SCOPE,
        "state" to "",
        "next" to "",
        "jump_type" to "native",
        "optional_scope_check" to "",
        "optional_scope_uncheck" to "",
        "customize_params" to CUSTOMIZE_PARAMS,
        "source_from" to "native",
        "device_platform" to "android",
        "app_identity" to appIdentity,
        "signature" to SIGNATURE,
    )

    /** 账号接口公共参数；device_id 必须是 19 位数字并持久化复用。 */
    internal fun commonParams(deviceId: String): Map<String, String> = linkedMapOf(
        "aid" to CAR_AID,
        "app_id" to CAR_AID,
        "app_name" to "byte_autoservice_lite",
        "version_code" to "100010",
        "version_name" to "1.0.10",
        "channel" to "bydSong",
        "sdk_aid" to SDK_AID,
        "caller_name" to "luna_open_sdk",
        "sdk_version_code" to "100000100",
        "sdk_version_name" to "0.0.1",
        "sdk_channel" to "Test",
        "vehicle_type" to "BYD",
        "device_brand" to "BYD",
        "device_type" to "BYD",
        "device_platform" to "android",
        "resolution" to "1920x1080",
        "os_version" to "13",
        "ac" to "wifi",
        "device_id" to deviceId,
        "did" to deviceId,
        "iid" to deviceId,
        "vehicle_id" to "qishui-$deviceId",
    )

    internal fun url(host: String, path: String, params: Map<String, String>): String {
        val query = (params + mapOf(
            "_timestamp" to (System.currentTimeMillis() / 1000).toString(),
            "_nonce" to (kotlin.random.Random.nextInt(0, 65536)).toString(),
        )).entries.joinToString("&") { (key, value) ->
            "${java.net.URLEncoder.encode(key, "UTF-8")}=${java.net.URLEncoder.encode(value, "UTF-8")}"
        }
        return "$host$path?$query"
    }

    /** 抖音 OAuth 出码/轮询使用纯 query，不附加车机账号接口的 _timestamp/_nonce。 */
    internal fun oauthUrl(host: String, path: String, params: Map<String, String>): String {
        val query = params.entries.joinToString("&") { (key, value) ->
            "${java.net.URLEncoder.encode(key, "UTF-8")}=${java.net.URLEncoder.encode(value, "UTF-8")}"
        }
        return "$host$path?$query"
    }

    /**
     * 生成一张 P-256 私钥与 PKCS#10 CSR（bd-ticket-guard 客户端证书请求）。
     * 每次授权新建一份，不读取其他客户端的身份。
     */
    internal fun createGuard(): CarGuard {
        val generator = java.security.KeyPairGenerator.getInstance("EC")
        generator.initialize(java.security.spec.ECGenParameterSpec("secp256r1"))
        val pair = generator.generateKeyPair()
        val subject = der(
            0x30,
            *listOf(3 to "bd-ticket-guard", 11 to "", 10 to "").map { (id, value) ->
                der(
                    0x31,
                    der(
                        0x30,
                        der(6, byteArrayOf(0x55, 4, id.toByte())),
                        der(12, value.toByteArray(Charsets.UTF_8)),
                    ),
                )
            }.toTypedArray(),
        )
        val algorithm = der(0x30, der(6, hexToBytes("2a8648ce3d040302")))
        // CertificationRequestInfo = version + subject + SubjectPublicKeyInfo + attributes。
        // 参考实现（GSQZ / Folia）按此结构生成；缺公钥字段服务端会拒绝 CSR。
        val info = der(
            0x30,
            der(2, byteArrayOf(0)),
            subject,
            pair.public.encoded,
            der(0xa0),
        )
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(pair.private)
            update(info)
            sign()
        }
        val request = der(0x30, info, algorithm, der(3, byteArrayOf(0), signature))
        // 官方协议要求该头是「PEM 文本再 base64」，不是 DER 的 base64。
        val pem = "-----BEGIN CERTIFICATE REQUEST-----\n" +
            request.toBase64Lines() +
            "\n-----END CERTIFICATE REQUEST-----\n"
        return CarGuard(
            guardKey = pair.private.encoded,
            csr = Base64.encodeToString(pem.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
        )
    }

    private fun ByteArray.toBase64Lines(): String =
        Base64.encodeToString(this, Base64.NO_WRAP).chunked(64).joinToString("\n")

    /** 生成带 ticket-guard 的账号接口请求头。 */
    internal fun guardHeaders(credential: QishuiCredential.Car, path: String): Map<String, String> {
        val key = keyFromPkcs8(credential.guardKey)
        val timestamp = System.currentTimeMillis() / 1000
        val content = "ticket=${credential.ticket}&path=$PREFIX$path&timestamp=$timestamp"
        val signature = Signature.getInstance("SHA256withECDSA").run {
            initSign(key)
            update(content.toByteArray(Charsets.UTF_8))
            sign()
        }
        val payload = buildJsonObjectString(
            mapOf(
                "ts_sign" to credential.guardTsSign,
                "req_content" to "ticket,path,timestamp",
                "req_sign" to Base64.encodeToString(signature, Base64.NO_WRAP),
                "timestamp" to timestamp,
            ),
        )
        val cert = if (credential.guardCert.contains("-----BEGIN")) {
            Base64.encodeToString(credential.guardCert.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
        } else {
            credential.guardCert
        }
        return linkedMapOf(
            "access-token" to credential.ticket,
            "bd-ticket-guard-version" to "1",
            "bd-ticket-guard-client-cert" to cert,
            "bd-ticket-guard-client-data" to Base64.encodeToString(payload.toByteArray(Charsets.UTF_8), Base64.NO_WRAP),
        )
    }

    /** 解析 bd-ticket-guard-server-data 响应头（base64 JSON）。 */
    internal fun readGuard(raw: String?): CarGuardResponse {
        require(!raw.isNullOrBlank()) { "missing guard header" }
        val json = runCatching {
            kotlinx.serialization.json.Json.parseToJsonElement(
                String(Base64.decode(raw, Base64.DEFAULT), Charsets.UTF_8),
            ) as JsonObject
        }.getOrNull() ?: throw IllegalStateException("invalid guard header")
        fun field(name: String): String = (json[name] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val cert = field("client_cert")
        if (cert.isBlank()) throw IllegalStateException("invalid guard header")
        return CarGuardResponse(
            ticket = field("ticket").ifBlank { throw IllegalStateException("invalid guard header") },
            tsSign = field("ts_sign").ifBlank { throw IllegalStateException("invalid guard header") },
            cert = if (cert.contains("-----BEGIN")) {
                Base64.encodeToString(cert.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            } else {
                cert
            },
        )
    }

    /** access_code 过期时间：秒/毫秒时间戳或剩余秒数；默认 6 小时。 */
    internal fun credentialExpiry(raw: String): Long {
        val value = raw.toLongOrNull() ?: 0
        val expires = when {
            value > 1_000_000_000_000 -> value
            value > 1_000_000_000 -> value * 1000
            value > 0 -> System.currentTimeMillis() + value * 1000
            else -> System.currentTimeMillis() + 6 * 3600 * 1000
        }
        require(expires > System.currentTimeMillis()) { "invalid credential expiry" }
        return expires
    }

    internal fun randomDeviceId(): String {
        val random = java.security.SecureRandom()
        val limit = java.math.BigInteger("9000000000000000000")
        val base = java.math.BigInteger("1000000000000000000")
        val value = java.math.BigInteger(64, random).mod(limit).add(base)
        return value.toString()
    }

    private fun keyFromPkcs8(pemOrBase64: String): PrivateKey {
        val base64 = pemOrBase64
            .replace("-----BEGIN PRIVATE KEY-----", "")
            .replace("-----END PRIVATE KEY-----", "")
            .replace("\\s".toRegex(), "")
        return KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(Base64.decode(base64, Base64.DEFAULT)))
    }

    private fun der(tag: Int, vararg values: ByteArray): ByteArray = der(tag, values.toList())

    private fun der(tag: Int, values: List<ByteArray>): ByteArray {
        val content = values.reduceOrNull { acc, item -> acc + item } ?: ByteArray(0)
        val length = content.size
        val header = when {
            length < 128 -> byteArrayOf(length.toByte())
            length < 256 -> byteArrayOf(0x81.toByte(), length.toByte())
            else -> byteArrayOf(0x82.toByte(), (length shr 8).toByte(), (length and 255).toByte())
        }
        return byteArrayOf(tag.toByte()) + header + content
    }

    private fun hexToBytes(hex: String): ByteArray =
        hex.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    internal fun md5Hex(value: String): String =
        java.security.MessageDigest.getInstance("MD5").digest(value.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun buildJsonObjectString(values: Map<String, Any>): String {
        val root = JsonObject(values.mapValues { (_, value) ->
            when (value) {
                is Number -> JsonPrimitive(value)
                is Boolean -> JsonPrimitive(value)
                else -> JsonPrimitive(value.toString())
            }
        })
        return root.toString()
    }
}

internal data class CarGuard(val guardKey: ByteArray, val csr: String) {
    override fun toString(): String = "CarGuard"
}

internal data class CarGuardResponse(val ticket: String, val tsSign: String, val cert: String) {
    override fun toString(): String = "CarGuardResponse"
}

internal fun JsonElement?.carText(): String = (this as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.carText(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

internal fun JsonObject.carObj(key: String): JsonObject? = this[key] as? JsonObject

internal fun JsonObject.carArray(key: String): JsonArray? = this[key] as? JsonArray
