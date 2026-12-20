package hex.anlaki.dev

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import org.json.JSONObject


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
        return if (hash.isNullOrEmpty() || hash == SHA256) recommended(context) else imported(context, hash)
    }

    fun installed(context: Context) = imports(context).listFiles().orEmpty()
        .filter { it.name.matches(Regex("[0-9a-f]{64}[.]gguf")) && it.nameWithoutExtension != SHA256 }
        .map { imported(context, it.nameWithoutExtension) }.sortedBy { it.name }

    // Before model selection existed, a verified built-in file implied selection.
    // An explicit empty preference distinguishes a first Hub install from that legacy case.
    fun selectedDigest(context: Context): String? {
        val saved = prefs(context).getString("active", null)
        return if (saved == null) SHA256 else saved.ifEmpty { null }
    }

    fun isPresent(context: Context) = selectedDigest(context) != null && active(context).let { it.file.isFile && (!it.recommended || it.file.length() == BYTES) }
    fun isVerified(context: Context) = selectedDigest(context) != null && active(context).verified()

    fun remove(context: Context, model: SpeechModel) {
        check(selectedDigest(context) != model.digest || !model.verified()) { "Select another model first" }
        model.delete()
        prefs(context).edit().remove(model.digest).remove("source:" + model.digest).apply()
    }

    fun source(context: Context, model: SpeechModel) = prefs(context).getString("source:" + model.digest, null)

    /** Keep new bytes out of the library until the engine has opened a speech session. */
    class Candidate(val model: SpeechModel, val staged: File? = null, val source: String? = null, val activate: Boolean = true) {
        fun select(context: Context) {
            val firstInstall = !activate && !isVerified(context)
            if (staged != null) {
                check(staged.renameTo(model.file)) { "Couldn't save the imported model" }
                model.markVerified()
            }
            val edit = prefs(context).edit().putString(model.digest, model.name)
            if (source != null) edit.putString("source:" + model.digest, source)
            if (activate) edit.putString("active", model.digest)
            else if (firstInstall) edit.putString("active", "")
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

    private fun partial(context: Context, file: Artifact) = File(imports(context), file.url.key() + ".part")

    /** Persist immutable identity, never the short-lived redirect URL. */
    internal fun pending(context: Context): Artifact? = runCatching {
        val saved = JSONObject(prefs(context).getString("pending", null) ?: return null)
        Artifact(saved.getString("id"), saved.getString("sha"), saved.getString("path"),
            saved.getLong("bytes"), saved.getString("hash")).takeIf { partial(context, it).length() > 0 }
    }.getOrNull()

    internal fun discard(context: Context, file: Artifact) {
        partial(context, file).delete()
        prefs(context).edit().remove("pending").apply()
    }

    internal fun prepareDownload(context: Context, client: HubClient, file: Artifact, activate: Boolean, progress: (Int) -> Unit): Candidate {
        val existing = recommended(context)
        if (file.hash == SHA256 && existing.file.length() == BYTES && existing.verify()) {
            return Candidate(existing, activate = activate)
        }
        val dir = imports(context)
        val part = partial(context, file)
        if (file.size != null && file.hash != null) {
            val saved = JSONObject().put("id", file.id).put("sha", file.sha).put("path", file.path)
                .put("bytes", file.size).put("hash", file.hash)
            prefs(context).edit().putString("pending", saved.toString()).apply()
        }
        dir.listFiles()?.filter { it != part && it.extension == "part" && System.currentTimeMillis() - it.lastModified() > 604800000L }
            ?.forEach { it.delete() }
        val digest = client.download(file, part, progress)
        client.ensureActive()
        try {
            return stage(context, part, digest, file.path.substringAfterLast('/'),
                "${file.id}@${file.sha} · ${file.path}", activate = activate)
        } catch (e: Exception) {
            part.delete()
            throw e
        }
    }
}
