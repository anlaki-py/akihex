package hex.anlaki.dev

import android.app.Activity
import android.view.View
import android.widget.LinearLayout
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** Hub browsing is scoped to this sheet. Only a confirmed download outlives it. */
internal class ModelBrowser(private val activity: Activity, private val ui: Ui) {
    private val sheet = Sheet(activity, ui, "Discover models", listOf(
        "Searches and downloads go to Hugging Face. Dictation stays on this phone.",
    ))
    private val query = ui.field("Name, owner/repo or Hugging Face URL").apply { setSingleLine() }
    private val status = ui.description("")
    private val rows = ui.vertical()
    private var language = ""
    private var search = Search("", "", starterModels)
    private var client: HubClient? = null
    private var worker: Thread? = null

    fun show() {
        sheet.setOnDismissListener { stop() }
        searchControls()
        sheet.show()
        loadSearch()
    }

    private fun stop() {
        client?.cancel()
        client = null
        worker?.interrupt()
        worker = null
    }

    private fun <T> run(label: String, work: (HubClient) -> T, success: (T) -> Unit) {
        stop()
        status.text = label
        val request = HubClient(File(activity.cacheDir, "hub"))
        client = request
        worker = thread(name = "akiHex-discovery") {
            val result = runCatching { work(request) }
            activity.runOnUiThread {
                if (client !== request || !sheet.isShowing || activity.isDestroyed) return@runOnUiThread
                client = null
                worker = null
                result.onSuccess(success).onFailure { status.text = it.message ?: "Request failed. Try again." }
            }
        }
    }

    private fun controls() {
        sheet.body.removeAllViews()
        sheet.footer.removeAllViews()
        rows.removeAllViews()
        status.text = ""
    }

    private fun searchControls() {
        controls()
        sheet.body.addView(query)
        sheet.body.addView(ui.space(8))
        sheet.body.addView(ui.segmented(listOf("" to "All", "ar" to "AR", "ary" to "Darija", "fr" to "FR", "en" to "EN"), language) {
            language = it
            submit()
        })
        sheet.body.addView(status)
        sheet.body.addView(rows)
        sheet.actions(listOf(ui.button("Search", primary = true) { submit() }), listOf(ui.button("Done") { sheet.dismiss() }))
        renderSearch()
    }

    private fun submit() {
        stop()
        query.clearFocus()
        try {
            search = Search(query.text.toString(), language, starterModels)
            renderSearch()
            loadSearch()
        } catch (e: IllegalArgumentException) {
            rows.removeAllViews()
            status.text = e.message
        }
    }

    private fun loadSearch() {
        val current = search
        run("Searching…", { hub -> current.load(hub::page) }) { renderSearch() }
    }

    private fun renderSearch() {
        rows.removeAllViews()
        val results = search.results()
        status.text = listOf(search.notice, when {
            results.isEmpty() -> "No matching public repositories shown"
            else -> "Select a repository to check its files"
        }).filter { it.isNotEmpty() }.joinToString(" · ")
        val card = ui.card()
        for (item in results) {
            card.row(ui.row(item.id, item.info) {
                if (worker == null) openRepo(item)
            })
        }
        rows.addView(card)
        if (search.more) rows.addView(ui.button("Load more") { if (worker == null) loadSearch() })
    }

    private fun openRepo(item: HubRepo) {
        controls()
        sheet.body.addView(ui.text(item.id, 15f, ui.semibold))
        sheet.body.addView(status)
        sheet.body.addView(rows)
        sheet.actions(listOf(ui.button("Back") { stop(); searchControls() }),
            listOf(ui.button("Retry") { openRepo(item) }))
        run("Reading files…", { hub ->
            val detail = hub.page("$HUB/api/models/" + item.id)
            val model = repo(JSONObject(detail.body)) ?: error("Restricted or non-speech repository")
            val sha = model.sha?.takeIf { it.matches(Regex("[0-9a-f]{40}")) } ?: error("Missing revision")
            val files = linkedMapOf<String, Artifact>()
            val pages = Pages("$HUB/api/models/" + model.id + "/tree/$sha?recursive=true&expand=false")
            var cached = detail.cached
            var partial = false
            while (pages.next != null) {
                val page = try { pages.read(hub::page) } catch (e: Exception) {
                    if (files.isEmpty()) throw e
                    partial = true
                    break
                }
                cached = cached || page.cached
                val entries = JSONArray(page.body)
                for (i in 0 until entries.length()) {
                    val file = treeFile(entries.optJSONObject(i) ?: continue, model.id, sha) ?: continue
                    files[file.path] = file
                    if (files.size >= 100) { partial = true; break }
                }
                if (partial) break
            }
            val note = listOfNotNull("Cached".takeIf { cached }, "Partial list".takeIf { pages.partial || partial },
                model.info, "Revision " + sha.take(10)).joinToString(" · ")
            note to files.values.toList()
        }) { (note, files) ->
            status.text = note
            FileList(files).show()
        }
    }

    private inner class FileList(val files: List<Artifact>) {
        private val matched = mutableMapOf<Artifact,String>()
        private val rejected = mutableMapOf<Artifact,String>()
        private val unknown = mutableSetOf<Artifact>()
        private var strict = false
        private val filter = ui.field("Quantization or filename")
        private val maxSize = ui.field("Max MB").apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER }
        private val list = ui.vertical()
        private val message = ui.description("")

        fun show() {
            if (files.isEmpty()) {
                rows.addView(ui.description("No GGUF speech files found."))
                return
            }
            rows.addView(ui.horizontal {
                addView(filter, LinearLayout.LayoutParams(0, -2, 2f))
                addView(maxSize, LinearLayout.LayoutParams(0, -2, 1f))
                addView(ui.button("Apply") { render() })
            })
            rows.addView(ui.row("Matching headers only", "A header match still needs a local engine check.",
                trailing = ui.switch(false) { strict = it; render() }))
            rows.addView(message)
            rows.addView(list)
            render()
        }

        fun render() {
            list.removeAllViews()
            val limit = maxSize.text.toString().toDoubleOrNull()?.times(1_000_000)
            val visible = files.filter { it.path.contains(filter.text.toString().trim(), true) &&
                (limit == null || (it.size != null && it.size <= limit)) }
            val pending = visible.filter { !it.unsupported && it !in matched && it !in rejected && it !in unknown }
            val displayed = visible.filter { !strict || it in matched }
            message.text = if (displayed.isEmpty()) "No files match the current filters" else ""
            if (pending.isNotEmpty()) list.addView(ui.button("Check headers (" + minOf(4,pending.size) + ")") {
                checkFiles(pending.take(4))
            })
            val card = ui.card()
            for (file in displayed) {
                val evidence = when {
                    file.unsupported -> "Unsupported shard or companion"
                    file in rejected -> rejected.getValue(file)
                    file in matched -> "Header match · " + matched.getValue(file)
                    file in unknown -> "Header unavailable · unverified"
                    else -> "Unchecked"
                }
                val info = listOfNotNull(file.quant, file.size?.let { "$it bytes" } ?: "Size unknown", evidence)
                val button = when {
                    file.unsupported || file in rejected -> null
                    file in pending -> ui.button("Check") { checkFiles(listOf(file)) }
                    else -> ui.button("Install") { confirm(file) }
                }
                card.row(ui.row(file.path, info.joinToString(" · "), below = button))
            }
            list.addView(card)
        }

        private fun checkFiles(batch: List<Artifact>) {
            if (worker != null) return
            val before = status.text
            run("Checking headers…", { hub ->
                batch.associateWith { file ->
                    try { Result.success(hub.probe(file)) }
                    catch (e: Gguf.Invalid) { Result.failure(e) }
                    catch (e: Exception) {
                        hub.ensureActive()
                        if (e is HubError && e.code != 416) throw e
                        Result.success(null)
                    }
                }
            }) { checks ->
                status.text = before
                checks.forEach { (file, result) ->
                    val arch = result.getOrNull()
                    when {
                        arch != null -> matched[file] = arch
                        result.isFailure -> rejected[file] = result.exceptionOrNull()?.message ?: "Invalid GGUF"
                        else -> unknown.add(file)
                    }
                }
                render()
            }
        }

        private fun confirm(file: Artifact) {
            val prompt = Sheet(activity, ui, "Install speech model?", listOf(
                file.id + " · " + file.path, file.size?.let { "$it bytes" } ?: "Download size unknown",
                if (file.hash == null) "No publisher checksum available." else "The download will be checked against the Hub SHA-256.",
                "Only install trusted files. Mobile data charges may apply. Activate separately after validation.",
            ))
            prompt.actions(listOf(ui.button("Cancel") { prompt.dismiss() }), listOf(ui.button("Install") {
                prompt.dismiss()
                sheet.dismiss()
                ModelTasks.download(activity, file)
            }))
            prompt.show()
        }
    }
}
