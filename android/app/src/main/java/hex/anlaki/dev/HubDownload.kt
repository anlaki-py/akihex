package hex.anlaki.dev

import java.io.File
import java.io.FileOutputStream
import java.io.IOException

internal fun transferLength(status: Int, range: String?, start: Long, size: Long?, length: Long): Long? {
    val expected = when (status) {
        200 -> size ?: length.takeIf { it >= 0 }
        206 -> checkRange(range, start, null, size)
        else -> error("Unexpected download status")
    }
    check(length < 0 || expected == length) { "Incorrect response length" }
    return expected
}

/** Resume identity includes immutable commit and full path. Re-resolve temporary redirects on retry. */
internal fun HubClient.download(file: Artifact, part: File, progress: (Int) -> Unit): String {
    require(!file.unsupported) { "A complete single-file speech model is required" }
    val expected = file.size
    if (file.hash == null || expected == null || part.length() > expected) part.delete()
    fun transfer() {
        val start = part.length()
        if (start == expected && start > 0) return
        request(file.url, if (start == 0L) null else "$start-") { response ->
            val append = response.responseCode == 206
            val remaining = transferLength(response.responseCode, response.getHeaderField("Content-Range"),
                start, expected, response.contentLengthLong)
            var have = if (append) start else 0L
            val total = remaining?.let { it + have }
            val space = part.parentFile!!.usableSpace - 32L * 1024 * 1024 + start
            check(total == null || total <= space) { "Not enough storage for this download" }
            response.inputStream.buffered(Gguf.PREFIX).use { input ->
                // Catch unsupported architectures even if Download beat the background preview.
                if (have == 0L) {
                    input.mark(Gguf.PREFIX)
                    val prefix = ByteArray(Gguf.PREFIX)
                    var used = 0
                    while (used < prefix.size) {
                        ensureActive()
                        val n = input.read(prefix, used, prefix.size - used)
                        if (n < 0) break
                        used += n
                    }
                    Gguf.architecture(prefix.inputStream(0, used))
                    input.reset()
                }
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        have += n
                        check(have <= space && (total == null || have <= total)) { "Download exceeds available space or declared size" }
                        output.write(buffer, 0, n)
                        if (total != null) progress((have * 100 / total).toInt())
                    }
                }
            }
            if (total != null && have != total) throw IOException("Download interrupted. Retry to resume")
        }
    }
    try {
        transfer()
    } catch (e: HubError) {
        if (e.code != 416) throw e
        part.delete()
        transfer()
    }
    ensureActive()
    val digest = part.inputStream().use { it.sha256() }
    if (file.hash != null && file.hash != digest) {
        part.delete()
        error("Checksum mismatch. Download again")
    }
    return digest
}
