package hex.anlaki.dev

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONObject

internal class HubError(val code: Int, message: String) : IOException(message)

internal fun String.key() = byteInputStream().use { it.sha256() }

internal fun checkRange(value: String?, start: Long, end: Long?, size: Long?): Long {
    val match = Regex("""bytes (\d+)-(\d+)/(\d+)""").matchEntire(value.orEmpty()) ?: error("Missing byte range")
    val (first, last, total) = match.groupValues.drop(1).map(String::toLong)
    check(first == start && last >= first && total > last && (size == null || total == size) &&
        last == minOf(end ?: Long.MAX_VALUE, total - 1)) { "Unexpected byte range" }
    return last - first + 1
}

internal fun InputStream.bounded(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val bytes = ByteArray(16384)
    while (true) {
        val n = read(bytes, 0, minOf(bytes.size, limit + 1 - out.size()))
        if (n < 0) return out.toByteArray()
        check(out.size() + n <= limit) { "Response too large" }
        out.write(bytes, 0, n)
    }
}

/** One request chain at a time per browser or transfer. No credentials, including on redirects. */
internal class HubClient(private val cache: File) {
    @Volatile private var current: HttpURLConnection? = null
    @Volatile private var cancelled = false
    fun cancel() {
        cancelled = true
        kotlin.concurrent.thread { current?.disconnect() }
    }
    fun ensureActive() {
        if (cancelled || Thread.currentThread().isInterrupted) throw InterruptedException("Cancelled")
    }

    fun <T> request(url: String, range: String? = null, read: (HttpURLConnection) -> T): T {
        var target = URL(url)
        var retries = 0
        for (hop in 0..9) {
            ensureActive()
            require(target.protocol == "https" && target.userInfo == null && target.port in listOf(-1,443) &&
                (target.host == "huggingface.co" || target.host.endsWith(".huggingface.co") || target.host.endsWith(".hf.co"))) {
                "Unexpected download host"
            }
            val connection = (target.openConnection() as HttpURLConnection).apply {
                connectTimeout = 12000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "akiHex/Android")
                setRequestProperty("Accept-Encoding", "identity")
                if (range != null) setRequestProperty("Range", "bytes=$range")
            }
            current = connection
            try {
                ensureActive()
                val code = connection.responseCode
                when (code) {
                    200, 206 -> {
                        check(connection.contentEncoding in listOf(null, "identity")) { "Unexpected encoding" }
                        return read(connection)
                    }
                    301, 302, 303, 307, 308 -> target = URL(target, connection.getHeaderField("Location") ?: error("Missing redirect"))
                    401, 403 -> throw HubError(code, "Restricted or unavailable model")
                    404 -> throw HubError(code, "Repository or file unavailable")
                    429, in 500..599 -> {
                        val delay = connection.getHeaderField("Retry-After")?.toLongOrNull()
                        if (retries >= 2 || (delay ?: 0) !in 0L..4L) {
                            throw HubError(code, if (code == 429) "Hub rate limit. Retry later" else "Hub unavailable")
                        }
                        Thread.sleep((delay?.times(1000) ?: (800L shl retries)) + kotlin.random.Random.nextLong(300))
                        retries++
                    }
                    else -> throw HubError(code, "Hub request failed ($code)")
                }
            } finally {
                connection.disconnect()
                current = null
            }
        }
        error("Too many redirects")
    }

    fun page(url: String): HubPage {
        ensureActive()
        require(url.startsWith("$HUB/api/models"))
        val file = File(cache, url.key())
        val cached = runCatching {
            val saved = JSONObject(file.readText())
            HubPage(saved.getString("body"), saved.opt("next") as? String, true)
        }.getOrNull()
        if (cached != null && System.currentTimeMillis() - file.lastModified() < 600000) return cached
        val result = try {
            request(url) { response ->
                val body = response.inputStream.use { it.bounded(4 shl 20).decodeToString() }
                val next = nextLink(response.getHeaderField("Link"), url)
                org.json.JSONTokener(body).nextValue().let { check(it is JSONObject || it is org.json.JSONArray) }
                HubPage(body, next)
            }
        } catch (e: IOException) {
            ensureActive()
            if (e is HubError && e.code < 500) throw e
            return cached ?: throw IOException("Offline or Hub unavailable")
        }
        runCatching {
            cache.mkdirs()
            cache.listFiles()?.sortedByDescending { it.lastModified() }?.drop(31)?.forEach { it.delete() }
            file.writeText(JSONObject().put("body", result.body).put("next", result.next).toString())
        }
        return result
    }

    fun probe(file: Artifact): String? {
        var budget = 262144
        while (budget <= 16777216) {
            val prefix = request(file.url, "0-" + (budget - 1)) { response ->
                if (response.responseCode != 206) return@request null
                val length = checkRange(response.getHeaderField("Content-Range"), 0, budget - 1L, file.size)
                response.inputStream.use { it.bounded(budget) }.also { check(it.size.toLong() == length) }
            } ?: return null
            try {
                return Gguf.inspect(prefix.inputStream(), file.size)
            } catch (_: java.io.EOFException) {
                if (prefix.size < budget) error("Truncated GGUF")
                budget *= 4
            }
        }
        return null
    }
}
