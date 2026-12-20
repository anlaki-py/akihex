package hex.anlaki.dev

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File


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
    internal val builtin = Artifact(REPOSITORY, REVISION, FILENAME, BYTES, SHA256)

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
        prefs(context).edit().remove(model.digest).remove("source:" + model.digest).apply()
    }

    fun source(context: Context, model: SpeechModel) = prefs(context).getString("source:" + model.digest, null)

    /** Keep new bytes out of the library until the engine has opened a speech session. */
    class Candidate(val model: SpeechModel, val staged: File? = null, val source: String? = null, val activate: Boolean = true) {
        fun select(context: Context) {
            if (staged != null) {
                check(staged.renameTo(model.file)) { "Couldn't save the imported model" }
                model.markVerified()
            }
            val edit = prefs(context).edit().putString(model.digest, model.name)
            if (source != null) edit.putString("source:" + model.digest, source)
            if (activate) edit.putString("active", model.digest)
            edit.apply()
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
            return stage(context, part, hash, name)
        } catch (failure: Throwable) {
            part.delete()
            throw failure
        }
    }

    private fun stage(context: Context, part: File, hash: String, name: String,
                      source: String? = null, activate: Boolean = true): Candidate {
        val existing = if (hash == SHA256) recommended(context) else imported(context, hash)
        if (existing.verified()) {
            part.delete()
            return Candidate(existing, source = source, activate = activate)
        }
        part.inputStream().buffered().use { Gguf.inspect(it, part.length()) }
        val model = if (hash == SHA256) existing.copy(file = File(imports(context), "$hash.gguf"))
            else existing.copy(name = name.dropLast(5).take(100).ifBlank { hash.take(8) })
        return Candidate(model, part, source, activate)
    }

    internal fun prepareDownload(context: Context, client: HubClient, file: Artifact, progress: (Int) -> Unit): Candidate {
        val existing = recommended(context)
        if (file.hash == SHA256 && existing.file.length() == BYTES && existing.verify()) return Candidate(existing)
        val dir = imports(context)
        val part = File(dir, file.url.key() + ".part")
        dir.listFiles()?.filter { it != part && it.extension == "part" && System.currentTimeMillis() - it.lastModified() > 604800000L }
            ?.forEach { it.delete() }
        val digest = client.download(file, part, progress)
        client.ensureActive()
        try {
            return stage(context, part, digest, file.path.substringAfterLast('/'),
                "${file.id}@${file.sha} · ${file.path}", activate = file == builtin)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }
}
