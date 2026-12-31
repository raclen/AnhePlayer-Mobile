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
    private const val BACKUP_DIRECTORY = "AnhePlayer"
    private const val JIANGUOYUN_WEBDAV_HOST = "dav.jianguoyun.com"
    private val jianguoyunUnquotedEtag = Regex("^[A-Za-z0-9_-]+$")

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

    /** 只读连通性探测：不创建目录，也不读取备份文件。 */
    suspend fun testConnection(
        url: String,
        username: String,
        password: String,
        client: OkHttpClient = httpClient,
    ): Boolean = withContext(Dispatchers.IO) {
        val base = validateBaseUrl(url)
        val auth = basicAuth(username, password)
        val code = propfindStatus(client, "$base/", auth)
        if (code == 404) {
            val parent = backupParentIfExplicit(base)
            if (parent != null) {
                return@withContext collectionReachable(propfindStatus(client, "$parent/", auth))
            }
        }
        collectionReachable(code)
    }

    /**
     * 每次同步/备份/恢复开始时解析一次目标目录，歌单与扩展文件共用同一位置。
     * 返回实际使用的基地址；createDirectory=false 且目录明确 404 时返回 null。
     * 目录 PROPFIND 返回 403/405/501 时按旧精确路径继续，不创建或更换路径。
     */
    suspend fun prepareTarget(
        url: String,
        username: String,
        password: String,
        createDirectory: Boolean,
        client: OkHttpClient = httpClient,
    ): String? = withContext(Dispatchers.IO) {
        val base = validateBaseUrl(url)
        val auth = basicAuth(username, password)
        val explicitParent = backupParentIfExplicit(base)
        val parentBase = explicitParent ?: base
        val singleDirectory = collectionUrl(parentBase, BACKUP_DIRECTORY)
        val singleCode = propfindStatus(client, singleDirectory, auth)
        when {
            collectionUnsupported(singleCode) -> base
            collectionReachable(singleCode) -> {
                if (explicitParent == null) return@withContext base
                // 旧版本在已带 /AnhePlayer 的地址后又拼了一层；旧双层存在时保留，不迁移。
                val legacyCode = propfindStatus(client, collectionUrl(base, BACKUP_DIRECTORY), auth)
                when {
                    collectionReachable(legacyCode) -> base
                    legacyCode == 404 -> parentBase
                    collectionUnsupported(legacyCode) -> base
                    else -> throw IOException("WebDAV 目录探测失败：HTTP $legacyCode")
                }
            }
            singleCode == 404 -> {
                if (!createDirectory) return@withContext null
                val parentCode = propfindStatus(client, "$parentBase/", auth)
                if (!collectionReachable(parentCode)) {
                    throw IOException("WebDAV 上级目录无法访问：HTTP $parentCode，请检查 WebDAV 地址和权限")
                }
                val mkcolCode = mkcol(client, singleDirectory, auth)
                if (mkcolCode in 200..299) return@withContext parentBase
                if (mkcolCode == 405 || mkcolCode == 409) {
                    // 并发首次同步时，其他设备可能已先创建目录；只有重新探测确认存在才算成功。
                    val recheckCode = propfindStatus(client, singleDirectory, auth)
                    if (collectionReachable(recheckCode)) return@withContext parentBase
                    if (recheckCode == 404 || collectionUnsupported(recheckCode)) {
                        throw IOException("WebDAV 创建 AnhePlayer 目录失败：HTTP $mkcolCode，请检查目录写入权限")
                    }
                    throw IOException("WebDAV 目录探测失败：HTTP $recheckCode")
                }
                throw IOException("WebDAV 创建 AnhePlayer 目录失败：HTTP $mkcolCode，请检查目录写入权限")
            }
            else -> throw IOException("WebDAV 目录探测失败：HTTP $singleCode")
        }
    }

    suspend fun getFile(
        url: String,
        username: String,
        password: String,
        path: String = WEBDAV_BACKUP_PATH,
        client: OkHttpClient = httpClient,
    ): WebDavFile = withContext(Dispatchers.IO) {
        val base = validateBaseUrl(url)
        val request = Request.Builder()
            .url(joinUrl(base, path))
            .header("Authorization", basicAuth(username, password))
            .get()
            .build()
        client.newCall(request).execute().use { response ->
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
            WebDavFile(
                content = text,
                strongEtag = parseStrongEtag(response.header("ETag"), request.url.host),
            )
        }
    }

    suspend fun putFile(
        url: String,
        username: String,
        password: String,
        content: String,
        remote: WebDavFile,
        path: String = WEBDAV_BACKUP_PATH,
        client: OkHttpClient = httpClient,
    ) = withContext(Dispatchers.IO) {
        val payload = content.toByteArray(Charsets.UTF_8)
        if (payload.size > MAX_RESPONSE_BYTES) throw IOException("WebDAV 文件超过大小限制")
        val base = validateBaseUrl(url)
        val auth = basicAuth(username, password)
        val targetUrl = joinUrl(base, path)
        val host = targetUrl.toHttpUrlOrNull()?.host
        // 新建必须 If-None-Match: *，更新必须携带强 ETag 的 If-Match，绝不无条件覆盖远端。
        val conditionHeaders = conditionalWriteHeaders(remote, host)

        val requestBuilder = Request.Builder()
            .url(targetUrl)
            .header("Authorization", auth)
            .put(payload.toRequestBody(jsonMediaType))
        conditionHeaders.forEach { (name, value) -> requestBuilder.header(name, value) }
        client.newCall(requestBuilder.build()).execute().use { response ->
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

    /**
     * 只接受 RFC 强 ETag（带双引号且非 W/ 弱校验）；缺失或格式异常时返回 null。
     * 仅官方坚果云 WebDAV 主机额外接受公开抓包中不带引号的 Base64URL 样式强 ETag。
     */
    internal fun parseStrongEtag(raw: String?, host: String? = null): String? {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty() || value.startsWith("W/", ignoreCase = true)) return null
        if (value.length >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            val inner = value.substring(1, value.length - 1)
            if (inner.any { it == '"' || it == '\r' || it == '\n' || it.code < 0x20 || it.code == 0x7F }) return null
            return value
        }
        if (isOfficialJianguoyunHost(host) && jianguoyunUnquotedEtag.matches(value)) return value
        return null
    }

    internal fun conditionalWriteHeaders(remote: WebDavFile, host: String? = null): Map<String, String> {
        if (!remote.exists) return mapOf("If-None-Match" to "*")
        val etag = parseStrongEtag(remote.strongEtag, host)
            ?: throw IOException("WebDAV 服务器未返回强 ETag，无法安全覆盖远程文件")
        return mapOf("If-Match" to etag)
    }

    private fun basicAuth(username: String, password: String): String =
        Credentials.basic(username, password, Charsets.UTF_8)

    private fun isOfficialJianguoyunHost(host: String?): Boolean =
        host != null && host.equals(JIANGUOYUN_WEBDAV_HOST, ignoreCase = true)

    private fun backupParentIfExplicit(base: String): String? {
        val parsed = base.toHttpUrlOrNull() ?: return null
        if (!parsed.encodedPath.endsWith("/$BACKUP_DIRECTORY")) return null
        val parent = base.removeSuffix("/$BACKUP_DIRECTORY")
        return parent.takeIf { it != base && it.isNotBlank() }
    }

    private fun collectionUrl(base: String, name: String): String {
        val trimmed = base.trimEnd('/')
        return if (name.isEmpty()) "$trimmed/" else "$trimmed/$name/"
    }

    private fun propfindStatus(client: OkHttpClient, url: String, auth: String): Int {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", auth)
            .header("Depth", "0")
            .method("PROPFIND", emptyBody)
            .build()
        return try {
            client.newCall(request).execute().use { it.code }
        } catch (e: IOException) {
            throw IOException("WebDAV 目录探测失败", e)
        }
    }

    private fun mkcol(client: OkHttpClient, url: String, auth: String): Int {
        val request = Request.Builder()
            .url(url)
            .header("Authorization", auth)
            .method("MKCOL", emptyBody)
            .build()
        return try {
            client.newCall(request).execute().use { it.code }
        } catch (e: IOException) {
            throw IOException("WebDAV 创建 AnhePlayer 目录失败", e)
        }
    }

    private fun collectionReachable(code: Int): Boolean =
        code == 200 || code == 204 || code == 207

    private fun collectionUnsupported(code: Int): Boolean =
        code == 403 || code == 405 || code == 501

    private fun joinUrl(base: String, relPath: String): String =
        "${base.trimEnd('/')}/${relPath.trimStart('/')}"
}
