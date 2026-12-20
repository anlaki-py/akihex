package hex.anlaki.dev

import android.content.Context
import java.io.File
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL


/**
 * Hex's recommended English model (`PARAKEET_UNIFIED_ENGLISH_ARTIFACT` in
 * src/transcription/artifacts.rs), pinned to the same revision and hash.
 *
 * The file lives in the app's external files directory so a development
 * machine can also `adb push` it there instead of downloading.
 */
object ModelStore {
    const val FILENAME = "parakeet-unified-en-0.6b-Q8_0.gguf"
    private const val REPOSITORY = "handy-computer/parakeet-unified-en-0.6b-gguf"
    private const val REVISION = "7e948f21b7bdbac698d3318db9d350f1096f3b6c"
    const val BYTES = 731_357_568L
    private const val SHA256 = "4b50b6dd862bf6e346929aaf4f5eaacec003bfa3f56462d6c874b41ef2f38795"
    private const val URL_STRING = "https://huggingface.co/$REPOSITORY/resolve/$REVISION/$FILENAME"

    fun dir(context: Context): File =
        File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }

    private fun prefs(context: Context) = context.getSharedPreferences("models", Context.MODE_PRIVATE)
    private fun imports(context: Context) = File(context.filesDir, "imports").apply { mkdirs() }

    fun recommended(context: Context): SpeechModel {
        val imported = File(imports(context), "$SHA256.gguf")
        val file = if (imported.isFile) imported else File(dir(context), FILENAME)
        return SpeechModel(file, "Parakeet Unified English", SHA256, recommended = true)
    }

    private fun imported(context: Context, hash: String) = SpeechModel(
        File(imports(context), "$hash.gguf"),
        prefs(context).getString(hash, null) ?: "Imported model ${hash.take(8)}",
        hash,
    )

    fun active(context: Context): SpeechModel {
        val hash = prefs(context).getString("active", null)
        return if (hash == null || hash == SHA256) recommended(context) else imported(context, hash)
    }

    fun installed(context: Context) = imports(context).listFiles().orEmpty()
        .filter { it.name.matches(Regex("[0-9a-f]{64}[.]gguf")) && it.nameWithoutExtension != SHA256 }
        .map { imported(context, it.nameWithoutExtension) }.sortedBy { it.name }

    fun isPresent(context: Context) = active(context).let { it.file.isFile && (!it.recommended || it.file.length() == BYTES) }
    fun isVerified(context: Context) = active(context).verified()

    fun remove(context: Context, model: SpeechModel) {
        check(active(context).digest != model.digest || !model.verified()) { "Select another model first" }
        model.delete()
        prefs(context).edit().remove(model.digest).apply()
    }

    /** Keep new bytes out of the library until the engine has opened a speech session. */
    class Candidate(val model: SpeechModel, val staged: File? = null) {
        fun select(context: Context) {
            if (staged != null) {
                check(staged.renameTo(model.file)) { "Couldn't save the imported model" }
                model.markVerified()
            }
            prefs(context).edit().putString(model.digest, model.name).putString("active", model.digest).apply()
        }
    }

    fun prepareImport(context: Context, uri: Uri, progress: (Int) -> Unit): Candidate {
        require(uri.scheme == "content") { "Choose a document from Files" }
        val resolver = context.contentResolver
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val (name, size) = resolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return@use null
            val name = cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) ?: return@use null
            val index = cursor.getColumnIndex(OpenableColumns.SIZE)
            name to if (index < 0 || cursor.isNull(index)) null else cursor.getLong(index)
        } ?: error("Couldn't read the model name")
        require(name.endsWith(".gguf", ignoreCase = true)) { "Choose a .gguf speech model" }
        val part = File(imports(context), "import.part")
        part.delete()
        try {
            val hash = resolver.openInputStream(uri)?.use { copyGguf(it, part, size, progress) }
                ?: error("Couldn't open the selected file")
            val model = if (hash == SHA256) {
                recommended(context).copy(file = File(imports(context), "$hash.gguf"))
            } else {
                imported(context, hash).copy(name = name.dropLast(5).take(100).ifBlank { hash.take(8) })
            }
            val existing = if (model.recommended) recommended(context) else model
            if (existing.verified()) {
                part.delete()
                return Candidate(existing)
            }
            return Candidate(model, part)
        } catch (failure: Throwable) {
            part.delete()
            throw failure
        }
    }

    fun prepareDefault(context: Context, progress: (Int) -> Unit): Candidate {
        val model = recommended(context)
        if (model.file.length() == BYTES && model.verify()) return Candidate(model)
        download(context) { have, total -> progress((have * 100 / total).toInt()) }
        return Candidate(recommended(context))
    }

    private fun download(context: Context, progress: (Long, Long) -> Unit) {
        val part = File(dir(context), "$FILENAME.part")
        var have = if (part.isFile) part.length() else 0L
        if (have > BYTES) {
            part.delete()
            have = 0
        }
        if (have < BYTES) {
            val connection = (URL(URL_STRING).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 20_000
                readTimeout = 30_000
                if (have > 0) setRequestProperty("Range", "bytes=$have-")
            }
            val code = connection.responseCode
            if (code == 200 && have > 0) have = 0 // The server ignored the range.
            if (code != 200 && code != 206) throw IllegalStateException("HTTP $code from Hugging Face")
            connection.inputStream.use { input ->
                FileOutputStream(part, have > 0).use { output ->
                    val buffer = ByteArray(1 shl 16)
                    var last = 0L
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        have += n
                        if (have - last > (1 shl 20)) {
                            progress(have, BYTES)
                            last = have
                        }
                    }
                }
            }
        }
        // A stream that ended early keeps its partial file for the next resume.
        if (have != BYTES) throw IllegalStateException("The download stopped at ${have shr 20} MB; try again to resume")
        progress(BYTES, BYTES)
        if (part.inputStream().use { it.sha256() } != SHA256) {
            part.delete()
            error("Download checksum mismatch. Try again")
        }
        val model = recommended(context).file
        model.delete()
        if (!part.renameTo(model)) throw IllegalStateException("could not move the download into place")
        recommended(context).markVerified()
    }
}
