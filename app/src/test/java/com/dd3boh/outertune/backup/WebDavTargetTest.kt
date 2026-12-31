package com.dd3boh.outertune.backup

import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.IOException

/** 仅用内存拦截器验证 WebDAV 目录解析与条件请求，不访问网络。 */
class WebDavTargetTest {
    private data class FakeResponse(
        val code: Int,
        val body: String = "",
        val etag: String? = null,
    )

    private class FakeServer(
        private val handler: (Request) -> FakeResponse,
    ) {
        val requests = mutableListOf<Request>()
        val client: OkHttpClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(false)
            .addInterceptor { chain ->
                val request = chain.request()
                requests += request
                val fake = handler(request)
                Response.Builder()
                    .request(request)
                    .protocol(Protocol.HTTP_1_1)
                    .code(fake.code)
                    .message("fake")
                    .apply { fake.etag?.let { header("ETag", it) } }
                    .body(fake.body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        fun calls(): List<String> = requests.map { it.method + " " + it.url.encodedPath }
    }

    private fun fakeServer(handler: (Request) -> FakeResponse): FakeServer = FakeServer(handler)

    private fun assertFailsWithIOException(expectedPart: String, block: suspend () -> Unit) {
        runBlocking {
            try {
                block()
                fail("应抛出 IOException：$expectedPart")
            } catch (error: IOException) {
                assertTrue(
                    "错误信息应包含 $expectedPart，实际：${error.message}",
                    error.message.orEmpty().contains(expectedPart),
                )
            }
        }
    }

    @Test
    fun `missing directory is created before file requests and resolves single base`() = runBlocking {
        for (configuredUrl in listOf(
            "https://dav.example.test/dav",
            "https://dav.example.test/dav/AnhePlayer",
        )) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(404)
                    "PROPFIND" to "/dav/" -> FakeResponse(207)
                    "MKCOL" to "/dav/AnhePlayer/" -> FakeResponse(201)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            val resolved = WebDavClient.prepareTarget(
                configuredUrl,
                "user",
                "pass",
                createDirectory = true,
                client = server.client,
            )
            assertEquals("https://dav.example.test/dav", resolved)
            assertEquals(
                listOf(
                    "PROPFIND /dav/AnhePlayer/",
                    "PROPFIND /dav/",
                    "MKCOL /dav/AnhePlayer/",
                ),
                server.calls(),
            )
            assertEquals("0", server.requests[0].header("Depth"))
            assertTrue(server.requests.all { it.header("Authorization") != null })
        }
    }

    @Test
    fun `explicit AnhePlayer input keeps existing legacy double directory and otherwise uses single`() = runBlocking {
        for ((legacyCode, expectedBase) in listOf(
            207 to "https://dav.example.test/dav/AnhePlayer",
            404 to "https://dav.example.test/dav",
        )) {
            for (createDirectory in listOf(true, false)) {
                val server = fakeServer { request ->
                    when (request.method to request.url.encodedPath) {
                        "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(207)
                        "PROPFIND" to "/dav/AnhePlayer/AnhePlayer/" -> FakeResponse(legacyCode)
                        else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                    }
                }
                val resolved = WebDavClient.prepareTarget(
                    "https://dav.example.test/dav/AnhePlayer",
                    "user",
                    "pass",
                    createDirectory = createDirectory,
                    client = server.client,
                )
                assertEquals(expectedBase, resolved)
                assertEquals(
                    listOf(
                        "PROPFIND /dav/AnhePlayer/",
                        "PROPFIND /dav/AnhePlayer/AnhePlayer/",
                    ),
                    server.calls(),
                )
            }
        }
    }

    @Test
    fun `restore resolution is read only and returns null when target directory is missing`() = runBlocking {
        val server = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(404)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val resolved = WebDavClient.prepareTarget(
            "https://dav.example.test/dav",
            "user",
            "pass",
            createDirectory = false,
            client = server.client,
        )
        assertNull(resolved)
        assertEquals(listOf("PROPFIND /dav/AnhePlayer/"), server.calls())
    }

    @Test
    fun `connection test is read only and supports explicit directory parent fallback`() = runBlocking {
        val rootServer = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/" -> FakeResponse(207)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        assertTrue(
            WebDavClient.testConnection(
                "https://dav.example.test/dav",
                "user",
                "pass",
                client = rootServer.client,
            ),
        )
        assertEquals(listOf("PROPFIND /dav/"), rootServer.calls())

        val explicitServer = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(404)
                "PROPFIND" to "/dav/" -> FakeResponse(207)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        assertTrue(
            WebDavClient.testConnection(
                "https://dav.example.test/dav/AnhePlayer",
                "user",
                "pass",
                client = explicitServer.client,
            ),
        )
        assertEquals(
            listOf("PROPFIND /dav/AnhePlayer/", "PROPFIND /dav/"),
            explicitServer.calls(),
        )
        assertTrue(explicitServer.requests.none { it.method == "MKCOL" })
    }

    @Test
    fun `mkcol conflict succeeds only when reprobe confirms directory exists`() = runBlocking {
        for (createCode in listOf(405, 409)) {
            var propfindCount = 0
            val success = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" ->
                        if (propfindCount++ == 0) FakeResponse(404) else FakeResponse(207)
                    "PROPFIND" to "/dav/" -> FakeResponse(207)
                    "MKCOL" to "/dav/AnhePlayer/" -> FakeResponse(createCode)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            val resolved = WebDavClient.prepareTarget(
                "https://dav.example.test/dav",
                "user",
                "pass",
                createDirectory = true,
                client = success.client,
            )
            assertEquals("https://dav.example.test/dav", resolved)
            assertEquals(
                listOf(
                    "PROPFIND /dav/AnhePlayer/",
                    "PROPFIND /dav/",
                    "MKCOL /dav/AnhePlayer/",
                    "PROPFIND /dav/AnhePlayer/",
                ),
                success.calls(),
            )

            var failedPropfindCount = 0
            val failed = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" ->
                        if (failedPropfindCount++ == 0) FakeResponse(404) else FakeResponse(404)
                    "PROPFIND" to "/dav/" -> FakeResponse(207)
                    "MKCOL" to "/dav/AnhePlayer/" -> FakeResponse(createCode)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            assertFailsWithIOException("HTTP $createCode") {
                WebDavClient.prepareTarget(
                    "https://dav.example.test/dav",
                    "user",
                    "pass",
                    createDirectory = true,
                    client = failed.client,
                )
            }
            assertEquals(4, failed.calls().size)
        }

        var deniedCount = 0
        val denied = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" ->
                    if (deniedCount++ == 0) FakeResponse(404) else FakeResponse(403)
                "PROPFIND" to "/dav/" -> FakeResponse(207)
                "MKCOL" to "/dav/AnhePlayer/" -> FakeResponse(409)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        assertFailsWithIOException("HTTP 409") {
            WebDavClient.prepareTarget(
                "https://dav.example.test/dav",
                "user",
                "pass",
                createDirectory = true,
                client = denied.client,
            )
        }
    }

    @Test
    fun `mkcol is skipped when parent directory is not reachable`() = runBlocking {
        for (parentCode in listOf(403, 404, 500)) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(404)
                    "PROPFIND" to "/dav/" -> FakeResponse(parentCode)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            assertFailsWithIOException("HTTP $parentCode") {
                WebDavClient.prepareTarget(
                    "https://dav.example.test/dav",
                    "user",
                    "pass",
                    createDirectory = true,
                    client = server.client,
                )
            }
            assertEquals(
                listOf("PROPFIND /dav/AnhePlayer/", "PROPFIND /dav/"),
                server.calls(),
            )
        }
    }

    @Test
    fun `unsupported directory propfind keeps legacy exact path without mkcol`() = runBlocking {
        for (code in listOf(403, 405, 501)) {
            for (configuredUrl in listOf(
                "https://dav.example.test/dav",
                "https://dav.example.test/dav/AnhePlayer",
            )) {
                val server = fakeServer { request ->
                    when (request.method to request.url.encodedPath) {
                        "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(code)
                        else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                    }
                }
                val resolved = WebDavClient.prepareTarget(
                    configuredUrl,
                    "user",
                    "pass",
                    createDirectory = true,
                    client = server.client,
                )
                assertEquals(configuredUrl, resolved)
                assertEquals(listOf("PROPFIND /dav/AnhePlayer/"), server.calls())
            }
        }
    }

    @Test
    fun `explicit AnhePlayer legacy probe fallback and unexpected errors are distinguished`() = runBlocking {
        for (code in listOf(403, 405, 501)) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(207)
                    "PROPFIND" to "/dav/AnhePlayer/AnhePlayer/" -> FakeResponse(code)
                    else -> throw AssertionError("意外请求：\${request.method} \${request.url.encodedPath}")
                }
            }
            val resolved = WebDavClient.prepareTarget(
                "https://dav.example.test/dav/AnhePlayer",
                "user",
                "pass",
                createDirectory = true,
                client = server.client,
            )
            assertEquals("https://dav.example.test/dav/AnhePlayer", resolved)
            assertTrue(server.requests.none { it.method == "MKCOL" })
        }

        val unexpected = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(207)
                "PROPFIND" to "/dav/AnhePlayer/AnhePlayer/" -> FakeResponse(500)
                else -> throw AssertionError("意外请求：\${request.method} \${request.url.encodedPath}")
            }
        }
        assertFailsWithIOException("HTTP 500") {
            WebDavClient.prepareTarget(
                "https://dav.example.test/dav/AnhePlayer",
                "user",
                "pass",
                createDirectory = true,
                client = unexpected.client,
            )
        }
        assertTrue(unexpected.requests.none { it.method == "MKCOL" })
    }

    @Test
    fun `old server fallback continues with legacy file get and conditional put`() = runBlocking {
        val server = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(405)
                "GET" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(404)
                "PUT" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(200)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val resolved = WebDavClient.prepareTarget(
            "https://dav.example.test/dav",
            "user",
            "pass",
            createDirectory = true,
            client = server.client,
        )!!
        val remote = WebDavClient.getFile(resolved, "user", "pass", client = server.client)
        assertNull(remote.content)
        WebDavClient.putFile(resolved, "user", "pass", "{}", remote, client = server.client)
        assertEquals(
            listOf(
                "PROPFIND /dav/AnhePlayer/",
                "GET /dav/AnhePlayer/AnhePlayerBackup.json",
                "PUT /dav/AnhePlayer/AnhePlayerBackup.json",
            ),
            server.calls(),
        )
        assertEquals("*", server.requests.last().header("If-None-Match"))
        assertTrue(server.requests.none { it.method == "MKCOL" })

        val explicitServer = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(501)
                "GET" to "/dav/AnhePlayer/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(404)
                "PUT" to "/dav/AnhePlayer/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(201)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val legacyBase = WebDavClient.prepareTarget(
            "https://dav.example.test/dav/AnhePlayer",
            "user",
            "pass",
            createDirectory = true,
            client = explicitServer.client,
        )!!
        assertEquals("https://dav.example.test/dav/AnhePlayer", legacyBase)
        val legacyRemote = WebDavClient.getFile(legacyBase, "user", "pass", client = explicitServer.client)
        assertNull(legacyRemote.content)
        WebDavClient.putFile(legacyBase, "user", "pass", "{}", legacyRemote, client = explicitServer.client)
        assertTrue(explicitServer.requests.none { it.method == "MKCOL" })
    }

    @Test
    fun `get conflict 409 and unexpected probe statuses are preserved as errors`() = runBlocking {
        for (probeCode in listOf(207, 405)) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(probeCode)
                    "GET" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(409)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            val resolved = WebDavClient.prepareTarget(
                "https://dav.example.test/dav",
                "user",
                "pass",
                createDirectory = true,
                client = server.client,
            )!!
            assertFailsWithIOException("HTTP 409") {
                WebDavClient.getFile(resolved, "user", "pass", client = server.client)
            }
            assertEquals(
                listOf("PROPFIND /dav/AnhePlayer/", "GET /dav/AnhePlayer/AnhePlayerBackup.json"),
                server.calls(),
            )
            assertTrue(server.requests.none { it.method == "MKCOL" || it.method == "PUT" })
        }

        for (probeCode in listOf(302, 401, 409, 500)) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(probeCode)
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            assertFailsWithIOException("HTTP $probeCode") {
                WebDavClient.prepareTarget(
                    "https://dav.example.test/dav",
                    "user",
                    "pass",
                    createDirectory = true,
                    client = server.client,
                )
            }
            assertEquals(listOf("PROPFIND /dav/AnhePlayer/"), server.calls())
        }
    }

    @Test
    fun `resolved route maps to the original effective baseline server key`() = runBlocking {
        val directKey = computeWebDavServerKey("https://dav.example.test/dav", "user")
        val explicitKey = computeWebDavServerKey("https://dav.example.test/dav/AnhePlayer", "user")
        assertEquals(directKey, computeWebDavServerKey("https://dav.example.test/dav/", "user"))
        assertNotEquals(directKey, explicitKey)

        val legacyServer = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(207)
                "PROPFIND" to "/dav/AnhePlayer/AnhePlayer/" -> FakeResponse(207)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val legacyResolved = WebDavClient.prepareTarget(
            "https://dav.example.test/dav/AnhePlayer",
            "user",
            "pass",
            createDirectory = true,
            client = legacyServer.client,
        )!!
        assertEquals(explicitKey, computeWebDavServerKey(legacyResolved, "user"))

        val singleServer = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "PROPFIND" to "/dav/AnhePlayer/" -> FakeResponse(207)
                "PROPFIND" to "/dav/AnhePlayer/AnhePlayer/" -> FakeResponse(404)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val singleResolved = WebDavClient.prepareTarget(
            "https://dav.example.test/dav/AnhePlayer",
            "user",
            "pass",
            createDirectory = true,
            client = singleServer.client,
        )!!
        assertEquals("https://dav.example.test/dav", singleResolved)
        assertEquals(directKey, computeWebDavServerKey(singleResolved, "user"))
    }

    @Test
    fun `jianguoyun unquoted etag is sent verbatim on if match without unconditional fallback`() = runBlocking {
        val server = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "GET" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(
                    code = 200,
                    body = "{}",
                    etag = "abc_123-XYZ",
                )
                "PUT" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(200)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val remote = WebDavClient.getFile(
            "https://dav.jianguoyun.com/dav",
            "user",
            "pass",
            client = server.client,
        )
        assertEquals("abc_123-XYZ", remote.strongEtag)
        WebDavClient.putFile(
            "https://dav.jianguoyun.com/dav",
            "user",
            "pass",
            "{\"updated\":true}",
            remote,
            client = server.client,
        )
        val put = server.requests.single { it.method == "PUT" }
        assertEquals("abc_123-XYZ", put.header("If-Match"))
        assertNull(put.header("If-None-Match"))
        assertTrue(server.requests.none { it.method == "MKCOL" })
    }

    @Test
    fun `other hosts keep strict etag parsing and never fall back to unconditional put`() = runBlocking {
        for (etag in listOf("abc_123-XYZ", "W/\"weak\"", "*", null)) {
            val server = fakeServer { request ->
                when (request.method to request.url.encodedPath) {
                    "GET" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(
                        code = 200,
                        body = "{}",
                        etag = etag,
                    )
                    else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
                }
            }
            val remote = WebDavClient.getFile(
                "https://dav.example.test/dav",
                "user",
                "pass",
                client = server.client,
            )
            assertNull(remote.strongEtag)
            assertFailsWithIOException("强 ETag") {
                WebDavClient.putFile(
                    "https://dav.example.test/dav",
                    "user",
                    "pass",
                    "{}",
                    remote,
                    client = server.client,
                )
            }
            assertEquals(listOf("GET /dav/AnhePlayer/AnhePlayerBackup.json"), server.calls())
        }
    }

    @Test
    fun `conditional write conflict 412 does not retry unconditionally`() = runBlocking {
        val server = fakeServer { request ->
            when (request.method to request.url.encodedPath) {
                "GET" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(
                    code = 200,
                    body = "{}",
                    etag = "\"etag-1\"",
                )
                "PUT" to "/dav/AnhePlayer/AnhePlayerBackup.json" -> FakeResponse(412)
                else -> throw AssertionError("意外请求：${request.method} ${request.url.encodedPath}")
            }
        }
        val remote = WebDavClient.getFile(
            "https://dav.example.test/dav",
            "user",
            "pass",
            client = server.client,
        )
        assertFailsWithIOException("其他设备修改") {
            WebDavClient.putFile(
                "https://dav.example.test/dav",
                "user",
                "pass",
                "{}",
                remote,
                client = server.client,
            )
        }
        val puts = server.requests.filter { it.method == "PUT" }
        assertEquals(1, puts.size)
        assertEquals("\"etag-1\"", puts.single().header("If-Match"))
        assertNull(puts.single().header("If-None-Match"))
    }
}
