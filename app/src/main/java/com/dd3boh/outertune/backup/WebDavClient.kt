package com.dd3boh.outertune.backup

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

internal object WebDavClient {
    const val WEBDAV_BACKUP_PATH = "/AnhePlayer/AnhePlayerBackup.json"
    const val WEBDAV_SYNC_DATA_PATH = "/AnhePlayer/AnhePlayerSyncData.json"
    const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val emptyBody = ByteArray(0).toRequestBody(null)

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .callTimeout(40, TimeUnit.SECONDS)
        .build()

    suspend fun testConnection(url: String, username: String, password: String): Boolean =
        withContext(Dispatchers.IO) {
            val base = validateUrl(url)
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
    ): String? = withContext(Dispatchers.IO) {
        val base = validateUrl(url)
        val request = Request.Builder()
            .url(joinUrl(base, path))
            .header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
            .get()
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code == 404) return@withContext null
            if (response.code !in 200..299) {
                throw IOException("WebDAV 读取失败：HTTP ${response.code}")
            }
            val body = response.body ?: return@withContext ""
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
        }
    }

    suspend fun putFile(
        url: String,
        username: String,
        password: String,
        content: String,
        path: String = WEBDAV_BACKUP_PATH,
    ) = withContext(Dispatchers.IO) {
        val payload = content.toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_RESPONSE_BYTES) throw IOException("WebDAV 文件超过大小限制")
        val base = validateUrl(url)
        val auth = Credentials.basic(username, password, Charsets.UTF_8)

        val dir = path.trimStart('/').substringBeforeLast('/', "")
        if (dir.isNotEmpty()) {
            val mkcol = Request.Builder()
                .url(joinUrl(base, dir))
                .header("Authorization", auth)
                .method("MKCOL", null)
                .build()
            runCatching { httpClient.newCall(mkcol).execute().close() }
        }

        val request = Request.Builder()
            .url(joinUrl(base, path))
            .header("Authorization", auth)
            .put(payload.toRequestBody(jsonMediaType))
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (response.code !in 200..299) {
                throw IOException("WebDAV 上传失败：HTTP ${response.code}")
            }
        }
    }

    private fun validateUrl(raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        require(trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
            "WebDAV URL 需以 http:// 或 https:// 开头"
        }
        return trimmed
    }

    private fun joinUrl(base: String, relPath: String): String =
        "${base.trimEnd('/')}/${relPath.trimStart('/')}"
}
