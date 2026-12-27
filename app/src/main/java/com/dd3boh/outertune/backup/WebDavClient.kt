package com.dd3boh.outertune.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/** WebDAV 读取结果：content 为 null 表示远端文件不存在（HTTP 404）。 */
internal data class WebDavFile(
    val content: String?,
    val strongEtag: String?,
) {
    val exists: Boolean get() = content != null

    companion object {
        val Missing = WebDavFile(content = null, strongEtag = null)
    }
}

internal object WebDavClient {
    const val WEBDAV_BACKUP_PATH = "/AnhePlayer/AnhePlayerBackup.json"
    const val WEBDAV_SYNC_DATA_PATH = "/AnhePlayer/AnhePlayerSyncData.json"
    const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val emptyBody = ByteArray(0).toRequestBody(null)

    internal val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        // 禁止任何重定向，避免 Basic Auth 凭据被带到其他主机或降级到明文 HTTP。
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    suspend fun testConnection(url: String, username: String, password: String): Boolean =
        withContext(Dispatchers.IO) {
            val base = validateBaseUrl(url)
            val request = Request.Builder()
                .url(base)
                .header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
                .header("Depth", "0")
                .method("PROPFIND", emptyBody)
                .build()
            httpClient.newCall(request).execute().use { response ->
                response.code in setOf(200, 204, 207)
            }
        }

    suspend fun getFile(
        url: String,
        username: String,
        password: String,
        path: String = WEBDAV_BACKUP_PATH,
    ): WebDavFile = withContext(Dispatchers.IO) {
        val base = validateBaseUrl(url)
        val request = Request.Builder()
            .url(joinUrl(base, path))
            .header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext WebDavFile.Missing
            if (response.code !in 200..299) {
                throw IOException("WebDAV 读取失败：HTTP ${response.code}")
            }
            val text = response.body.let { body ->
                if (body.contentLength() > MAX_RESPONSE_BYTES) {
                    throw IOException("WebDAV 文件超过大小限制")
                }
                val output = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                body.byteStream().use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        if (output.size() + read > MAX_RESPONSE_BYTES) {
                            throw IOException("WebDAV 文件超过大小限制")
                        }
                        output.write(buffer, 0, read)
                    }
                }
                output.toByteArray().toString(Charsets.UTF_8)
            }.orEmpty()
            WebDavFile(content = text, strongEtag = parseStrongEtag(response.header("ETag")))
        }
    }

    suspend fun putFile(
        url: String,
        username: String,
        password: String,
        content: String,
        remote: WebDavFile,
        path: String = WEBDAV_BACKUP_PATH,
    ) = withContext(Dispatchers.IO) {
        val payload = content.toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_RESPONSE_BYTES) throw IOException("WebDAV 文件超过大小限制")
        val base = validateBaseUrl(url)
        val auth = Credentials.basic(username, password, Charsets.UTF_8)
        // 新建必须 If-None-Match: *，更新必须携带强 ETag 的 If-Match，绝不无条件覆盖远端。
        val conditionHeaders = conditionalWriteHeaders(remote)

        val dir = path.trimStart('/').substringBeforeLast('/', "")
        if (dir.isNotEmpty()) {
            val mkcol = Request.Builder()
                .url(joinUrl(base, dir))
                .header("Authorization", auth)
                .method("MKCOL", null)
                .build()
            runCatching { httpClient.newCall(mkcol).execute().close() }
        }

        val requestBuilder = Request.Builder()
            .url(joinUrl(base, path))
            .header("Authorization", auth)
            .put(payload.toRequestBody(jsonMediaType))
        conditionHeaders.forEach { (name, value) -> requestBuilder.header(name, value) }
        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (response.code == 412) {
                throw IOException("WebDAV 远程文件已被其他设备修改，请重新同步")
            }
            if (response.code !in 200..299) {
                throw IOException("WebDAV 上传失败：HTTP ${response.code}")
            }
        }
    }

    internal fun validateBaseUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        val parsed = trimmed.toHttpUrlOrNull()
        require(parsed != null && parsed.scheme == "https" && parsed.host.isNotBlank()) {
            "WebDAV 地址必须使用 HTTPS 且格式有效"
        }
        require(parsed.username.isEmpty() && parsed.password.isEmpty()) {
            "WebDAV 地址不能包含账号或密码"
        }
        require(parsed.query == null && parsed.fragment == null) {
            "WebDAV 地址不能包含查询参数或片段"
        }
        return trimmed
    }

    /** 只接受 RFC 强 ETag（带双引号且非 W/ 弱校验）；缺失或格式异常时返回 null。 */
    internal fun parseStrongEtag(raw: String?): String? {
        val value = raw?.trim().orEmpty()
        if (value.length < 2 || value.startsWith("W/", ignoreCase = true)) return null
        if (!value.startsWith("\"") || !value.endsWith("\"")) return null
        val inner = value.substring(1, value.length - 1)
        if (inner.any { it == '\"' || it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) return null
        return value
    }

    internal fun conditionalWriteHeaders(remote: WebDavFile): Map<String, String> {
        if (!remote.exists) return mapOf("If-None-Match" to "*")
        val etag = parseStrongEtag(remote.strongEtag)
            ?: throw IOException("WebDAV 服务器未返回强 ETag，无法安全覆盖远程文件")
        return mapOf("If-Match" to etag)
    }

    private fun joinUrl(base: String, relPath: String): String =
        "${base.trimEnd('/')}/${relPath.trimStart('/')}"
}
