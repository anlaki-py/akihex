package hex.anlaki.dev

import java.net.URI
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

internal const val HUB = "https://huggingface.co"
private const val ASR = "automatic-speech-recognition"
private val repoPattern = Regex("""[\w.-]+/[\w.-]+""")
private fun safePath(path: String) = path.split('/').all {
    it.isNotBlank() && it != "." && it != ".." && '\\' !in it && it.none(Char::isISOControl)
}
private fun encode(value: String) = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
private fun JSONObject.string(key: String) = (opt(key) as? String)?.takeIf { it.isNotBlank() }
private fun JSONObject.strings(key: String): List<String> = optJSONArray(key)?.let { values ->
    (0 until values.length()).mapNotNull { values.opt(it) as? String }
} ?: listOfNotNull(string(key))

internal val languages = mapOf("ar" to listOf("arabic","العربية"), "ary" to listOf("darija","moroccan arabic","الدارجة"),
    "fr" to listOf("french","français"), "en" to listOf("english"))

internal fun languageCode(value: String) = languages.entries.firstOrNull {
    value.lowercase() == it.key || value.lowercase() in it.value
}?.key

internal fun directId(input: String): String? {
    if ('/' !in input) return null
    val id = input.removePrefix("$HUB/").trimEnd('/')
    require(repoPattern.matches(id) && safePath(id)) { "Enter owner/repo or a Hugging Face model URL" }
    return id
}

internal data class HubRepo(val id: String, val sha: String? = null, val languages: Set<String> = emptySet(),
    val license: String? = null, val declared: Boolean = false, val downloads: Long = 0) {
    val info get(): String {
        val labels = languages.take(4).map {
            when (it) {
                "ary" -> "Darija"
                "ar" -> "Arabic"
                "fr" -> "French"
                "en" -> "English"
                else -> it.uppercase()
            }
        }
        val extra = if (languages.size > labels.size) " +${languages.size - labels.size}" else ""
        return labels.joinToString(", ").ifEmpty { "Languages unknown" } + extra
    }
}

internal fun repo(data: JSONObject): HubRepo? {
    val id = data.string("id") ?: data.string("modelId") ?: return null
    if (!repoPattern.matches(id) || !safePath(id)) return null
    if (data.optBoolean("private") || data.optBoolean("disabled") ||
        (!data.isNull("gated") && data.opt("gated") != false)) return null
    val card = data.optJSONObject("cardData")
    val task = data.string("pipeline_tag") ?: card?.string("pipeline_tag")
    if (task != null && task != ASR) return null
    val tags = data.strings("tags")
    val codes = card?.strings("language").orEmpty().map { languageCode(it) ?: it.lowercase() } +
        tags.mapNotNull(::languageCode)
    return HubRepo(id, data.string("sha"), codes.toSet(), card?.string("license")
        ?: tags.firstOrNull { it.startsWith("license:") }?.substringAfter(':'),
        "transcribe.cpp" in tags || data.string("library_name") == "transcribe.cpp", data.optLong("downloads"))
}

internal fun modelSize(bytes: Long?): String = when {
    bytes == null || bytes <= 0 -> "Size unknown"
    bytes < 100_000 -> "<0.1 MB"
    else -> java.text.DecimalFormat("#,##0.#", java.text.DecimalFormatSymbols.getInstance(java.util.Locale.US))
        .format(bytes / 1_000_000.0) + " MB"
}

internal data class Artifact(val id: String, val sha: String, val path: String, val size: Long?, val hash: String?) {
    init {
        require(repoPattern.matches(id) && safePath(id) && sha.matches(Regex("[a-f0-9]{40}")))
        require(safePath(path) && path.endsWith(".gguf", true))
    }
    val url get() = "$HUB/$id/resolve/$sha/" + path.split('/').joinToString("/") { encode(it) }
    val quant get() = Regex("""(?i)(?:^|[-_./])(Q[2-8](?:_[A-Z0-9]+)*|BF16|F16|F32)(?=[-_. /]|$)""")
        .find(path)?.groupValues?.get(1)?.uppercase()
    val unsupported get() = Regex("""(?i)(-\d+-of-\d+\.gguf$|(?:^|[._/-])(mmproj|projector|vad|silero|diarization|sortformer|langid)(?:$|[-_./]))""").containsMatchIn(path)
}

internal fun treeFile(data: JSONObject, id: String, sha: String): Artifact? {
    val path = data.string("path") ?: return null
    if (data.string("type") != "file" || !path.endsWith(".gguf", true) || !safePath(path)) return null
    val hash = data.optJSONObject("lfs")?.string("oid")?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }
    return Artifact(id, sha, path, (data.opt("size") as? Number)?.toLong(), hash)
}

internal data class HubPage(val body: String, val next: String? = null, val cached: Boolean = false)

internal fun nextLink(header: String?, url: String): String? {
    val entries = Regex("""<([^>]+)>((?:[^",<]|"[^"]*")*)""")
    val rel = Regex("""(?i);\s*rel\s*=\s*("[^"]*"|[^;,\s]+)""")
    for (entry in entries.findAll(header.orEmpty())) {
        val relations = rel.find(entry.groupValues[2])?.groupValues?.get(1)?.trim('"') ?: continue
        if ("next" !in relations.split(' ')) continue
        val next = URI(url).resolve(entry.groupValues[1])
        require(next.scheme == "https" && next.rawAuthority == "huggingface.co" && next.rawPath == URI(url).rawPath)
        return next.toString()
    }
    return null
}

internal class Pages(start: String) {
    var next: String? = start
        private set
    private val seen = mutableSetOf<String>()
    var partial = false
        private set

    fun read(fetch: (String) -> HubPage): HubPage {
        val url = checkNotNull(next)
        val page = fetch(url)
        seen.add(url)
        partial = page.next in seen || (seen.size >= 8 && page.next != null)
        next = page.next.takeUnless { partial }
        return page
    }
}

internal class Search(input: String, language: String, curated: List<HubRepo>) {
    private val query = input.trim().replace(Regex("\\s+"), " ")
    private val direct = directId(query)
    private val lang = languageCode(query) ?: language
    private val term = if (languageCode(query) != null) "" else query.lowercase()
    private val rows = linkedMapOf<String, HubRepo>()
    private val lanes = mutableListOf<Pages>()
    var notice = ""
    val more get() = lanes.any { it.next != null }

    init {
        if (direct != null) {
            lanes.add(Pages("$HUB/api/models/$direct"))
        } else {
            val base = "$HUB/api/models?pipeline_tag=$ASR&gated=false&limit=20&sort=downloads&full=true&cardData=true"
            val search = if (term.isBlank()) "" else "&search=" + encode(term)
            val filter = if (lang.isEmpty()) "" else "&filter=" + encode(lang)
            val urls = linkedSetOf<String>()
            if (term.isNotBlank()) {
                urls.add(base + search)
                val words = term.split(' ', '-').filter { it.isNotBlank() }
                if (words.size > 1) {
                    urls.add(base + "&search=" + encode(words.joinToString("-")))
                    urls.add(base + "&search=" + encode(words.first()))
                }
            } else {
                urls.add("$base&author=handy-computer$filter")
                urls.add("$base&filter=transcribe.cpp$filter")
                urls.add("$base&filter=gguf$filter")
            }
            if (lang.isNotEmpty()) urls.add(base + search + filter)
            urls.forEach { lanes.add(Pages(it)) }
            curated.filter { term in it.id.lowercase() }.forEach { rows[it.id.lowercase()] = it }
        }
    }

    fun results() = rows.values.filter { direct != null || lang.isEmpty() || it.languages.isEmpty() || lang in it.languages }
        .sortedWith(compareByDescending<HubRepo> { term.isNotEmpty() && term in it.id.lowercase() }
            .thenByDescending { lang in it.languages }.thenByDescending { it.declared }.thenByDescending { it.downloads })

    fun load(fetch: (String) -> HubPage) {
        val messages = mutableSetOf<String>()
        for (lane in lanes.filter { it.next != null }) {
            try {
                val page = lane.read(fetch)
                if (page.cached) messages.add("Cached")
                if (lane.partial) messages.add("Partial results")
                val data = if (direct == null) JSONArray(page.body) else JSONArray().put(JSONObject(page.body))
                for (i in 0 until data.length()) {
                    val model = repo(data.optJSONObject(i) ?: continue) ?: continue
                    rows[model.id.lowercase()] = model
                }
            } catch (e: Exception) {
                if (Thread.currentThread().isInterrupted) throw e
                messages.add("Incomplete · " + (e.message ?: "Search failed").take(100))
                if (e is HubError && e.code == 429) break
            }
        }
        notice = messages.joinToString(" · ")
    }
}
