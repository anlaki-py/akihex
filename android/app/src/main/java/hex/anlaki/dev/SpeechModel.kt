package hex.anlaki.dev

import java.io.File
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** The digest identifies the bytes, never the name supplied by a document provider. */
data class SpeechModel(
    val file: File,
    val name: String,
    val digest: String,
    val recommended: Boolean = false,
) {
    private val marker get() = File(file.path + ".verified")
    private fun stamp() = "${file.length()}:${file.lastModified()}:$digest"

    fun verified() = file.isFile && marker.isFile && runCatching { marker.readText() == stamp() }.getOrDefault(false)

    fun markVerified() = marker.writeText(stamp())

    fun verify(): Boolean {
        if (verified()) return true
        val actual = file.inputStream().use { it.sha256() }
        if (actual != digest) return false
        markVerified()
        return true
    }

    fun delete() {
        check(!file.exists() || file.delete()) { "Couldn't remove the model" }
        marker.delete()
    }
}

internal fun InputStream.sha256(): String {
    val hash = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(1 shl 20)
    while (true) {
        val count = read(buffer)
        if (count < 0) break
        hash.update(buffer, 0, count)
    }
    return hash.digest().joinToString("") { "%02x".format(it) }
}

/** Reject invalid headers before copying a large document. The engine checks architecture and tensors. */
internal fun copyGguf(input: InputStream, part: File, size: Long?, progress: (Int) -> Unit): String {
    val hash = MessageDigest.getInstance("SHA-256")
    val header = ByteArray(24)
    try {
        java.io.DataInputStream(input).readFully(header)
    } catch (_: java.io.EOFException) {
        error("Incomplete GGUF header")
    }
    val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
    require(fields.int == 0x46554747 && fields.int in 2..3 && fields.long > 0 && fields.long > 0) {
        "Choose a GGUF v2 or v3 speech model"
    }
    val space = part.parentFile!!.usableSpace - 32L * 1024 * 1024
    val buffer = ByteArray(1 shl 20)
    var total = header.size.toLong()
    part.outputStream().use { output ->
        hash.update(header)
        output.write(header)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            total += n
            check(total <= space) { "Not enough storage for this model" }
            hash.update(buffer, 0, n)
            output.write(buffer, 0, n)
            if (size != null && size > 0) progress((total * 100 / size).coerceAtMost(100).toInt())
        }
    }
    check(total > header.size && (size == null || size <= 0 || total == size)) { "Incomplete model file" }
    return hash.digest().joinToString("") { "%02x".format(it) }
}
