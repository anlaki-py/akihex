package hex.anlaki.dev

import java.io.DataInputStream
import java.io.InputStream

/** Bounded little-endian GGUF directory inspection. The native loader checks family-specific tensors. */
internal class Gguf private constructor(input: InputStream) {
    private val data = DataInputStream(input)
    private var offset = 0L
    private fun advance(n: Long) {
        if (n !in 0..(64L * 1024 * 1024 - offset)) throw Invalid("Oversized GGUF directory")
        offset += n
    }
    private fun int(): Int { advance(4); return Integer.reverseBytes(data.readInt()) }
    private fun long(): Long { advance(8); return java.lang.Long.reverseBytes(data.readLong()) }
    private fun skip(n: Long) {
        advance(n)
        var left = n
        while (left > 0) {
            val count = data.skip(left)
            if (count == 0L) { data.readByte(); left-- } else left -= count
        }
    }
    private fun string(): String {
        val length = long()
        if (length !in 1..4096L) throw Invalid("Invalid GGUF key")
        advance(length)
        return ByteArray(length.toInt()).also { data.readFully(it) }.decodeToString()
    }
    private fun value(type: Int, count: Long = 1) {
        when (type) {
            0, 1, 7 -> skip(count)
            2, 3 -> skip(count * 2)
            4, 5, 6 -> skip(count * 4)
            10, 11, 12 -> skip(count * 8)
            8 -> repeat(count.toInt()) { skip(long()) }
            9 -> {
                val inner = int()
                val n = long()
                if (inner == 9 || n !in 0..4000000L) throw Invalid("Invalid GGUF array")
                value(inner, n)
            }
            else -> throw Invalid("Unknown GGUF metadata type")
        }
    }

    private fun inspectDirectory(size: Long?, architectureOnly: Boolean = false): String {
        if (int() != 0x46554747 || int() !in 2..3) throw Invalid("Expected a GGUF v2 or v3 speech model")
        val tensors = long()
        val keys = long()
        if (tensors !in 1..100000L || keys !in 1..100000L) throw Invalid("Invalid GGUF counts")
        var architecture: String? = null
        var alignment = 32
        repeat(keys.toInt()) {
            val key = string()
            val type = int()
            when (key) {
                "general.architecture" -> {
                    if (type != 8 || architecture != null) throw Invalid("Invalid architecture field")
                    val name = string()
                    if (name !in speech) throw Invalid("Unsupported speech architecture: $name")
                    if (architectureOnly) return name
                    architecture = name
                }
                "general.alignment" -> {
                    if (type != 4) throw Invalid("Invalid alignment field")
                    alignment = int()
                    if (alignment !in 1..4096 || alignment.countOneBits() != 1) throw Invalid("Invalid alignment")
                }
                "split.count" -> {
                    if (type != 2) throw Invalid("Invalid shard count")
                    advance(2)
                    if (java.lang.Short.reverseBytes(data.readShort()).toInt() != 1) throw Invalid("Split models aren't supported")
                }
                else -> value(type)
            }
        }
        var minimum = 0L
        repeat(tensors.toInt()) {
            string()
            val dimensions = int()
            if (dimensions !in 1..4) throw Invalid("Invalid tensor dimensions")
            var elements = 1L
            repeat(dimensions) {
                val width = long()
                if (width !in 1..(Long.MAX_VALUE / elements)) throw Invalid("Invalid tensor size")
                elements *= width
            }
            val type = int()
            val start = long()
            if (type !in 0..41 || start < 0 || start % alignment != 0L) throw Invalid("Invalid tensor descriptor")
            // A lower bound for quantized types. The pinned engine checks exact block sizes.
            val stride = when (type) { 0 -> 4; 1, 30 -> 2; else -> 0 }
            if (stride > 0 && elements > Long.MAX_VALUE / stride) throw Invalid("Oversized tensor")
            val bytes = if (stride == 0) maxOf(1L, elements / 8) else elements * stride
            if (start > Long.MAX_VALUE - bytes) throw Invalid("Invalid tensor offset")
            minimum = maxOf(minimum, start + bytes)
        }
        val base = (offset + alignment - 1) / alignment * alignment
        if (size != null && minimum > size - base) throw Invalid("Incomplete tensor data")
        return architecture ?: throw Invalid("Missing GGUF architecture")
    }

    class Invalid(message: String) : IllegalArgumentException(message)

    companion object {
        // transcribe.cpp bcb639f, src/transcribe-arch.cpp and each registered model.cpp with init_context.
        private val speech = setOf("canary", "canary_qwen", "cohere_asr", "funasr_nano", "gigaam",
            "granite_speech", "granite_speech5_ctc", "granite_speech_nar", "medasr", "moonshine",
            "moonshine_streaming", "moss", "parakeet", "qwen3_asr", "sensevoice", "voxtral",
            "voxtral_realtime", "whisper")
        const val PREFIX = 32 * 1024

        /** A missing early key is inconclusive. Installation always inspects the entire directory. */
        fun architecture(input: InputStream): String? = try {
            Gguf(input).inspectDirectory(null, architectureOnly = true)
        } catch (_: java.io.EOFException) {
            null
        }

        fun inspect(input: InputStream, size: Long?) = Gguf(input).inspectDirectory(size)
    }
}
