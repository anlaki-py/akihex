package hex.anlaki.dev

import android.app.Activity
import android.view.View
import android.view.inputmethod.EditorInfo
import java.io.File
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject

/** Hub browsing is scoped to this sheet. Only a confirmed download outlives it. */
internal class ModelBrowser(private val activity: Activity, private val ui: Ui) {
    private val sheet = Sheet(activity, ui, "Discover models")
    private val query = ui.field("Search by name or paste a Hub URL").apply {
        setSingleLine()
        imeOptions = EditorInfo.IME_ACTION_SEARCH
        setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) submit()
            action == EditorInfo.IME_ACTION_SEARCH
        }
    }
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

    private fun <T> run(label: String, retry: (() -> Unit)? = null, work: (HubClient) -> T, success: (T) -> Unit) {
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
                result.onSuccess(success).onFailure {
                    status.text = it.message ?: "Request failed. Try again."
                    if (retry != null) rows.addView(ui.button("Retry") { retry() })
                }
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
        sheet.heading("Discover models")
        sheet.body.addView(ui.description("Search Hugging Face. Dictation stays on your phone."))
        sheet.body.addView(ui.space(12))
        sheet.body.addView(query)
        sheet.body.addView(ui.space(8))
        sheet.body.addView(ui.segmented(listOf("" to "All", "ar" to "AR", "ary" to "Darija", "fr" to "FR", "en" to "EN"), language) {
            language = it
            submit()
        })
        sheet.body.addView(ui.space(12))
        sheet.body.addView(status)
        sheet.body.addView(rows)
        sheet.actions(listOf(ui.button("Search", primary = true) { submit() }), listOf(ui.button("Done") { sheet.dismiss() }))
        renderSearch()
    }

    private fun submit() {
        stop()
        query.clearFocus()
        sheet.window?.insetsController?.hide(android.view.WindowInsets.Type.ime())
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
        run("Searching…", work = { hub -> current.load(hub::page) }) { renderSearch() }
    }

    private fun renderSearch() {
        rows.removeAllViews()
        val results = search.results()
        status.text = listOf(search.notice, when {
            results.isEmpty() -> "No matching public repositories shown"
            else -> "Choose a model to see downloads"
        }).filter { it.isNotEmpty() }.joinToString(" · ")
        val card = ui.card()
        for (item in results) {
            card.row(ui.row(item.id, item.info) {
                if (worker == null) openRepo(item)
            })
        }
        rows.addView(ui.space(10))
        rows.addView(card)
        if (search.more) rows.addView(ui.button("Load more") { if (worker == null) loadSearch() })
    }

    private fun openRepo(item: HubRepo) {
        controls()
        sheet.heading(item.id.substringAfter('/'))
        sheet.body.addView(ui.description("By " + item.id.substringBefore('/')))
        sheet.body.addView(status)
        sheet.body.addView(rows)
        sheet.actions(listOf(ui.button("Back") { stop(); searchControls() }),
            listOf(ui.button("Done") { sheet.dismiss() }))
        run("Loading downloads…", retry = { openRepo(item) }, work = { hub ->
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
                model.info, model.license?.uppercase()).joinToString(" · ")
            note to files.values.toList()
        }) { (note, files) ->
            status.text = note
            FileList(files).show()
        }
    }

    private inner class FileList(val files: List<Artifact>) {
        private val recognized = mutableSetOf<Artifact>()
        private val rejected = mutableMapOf<Artifact, String>()
        private val attempted = mutableSetOf<Artifact>()
        private var strict = false
        private var count = 6
        private val filter = ui.field("Filename or quantization").apply { setSingleLine() }
        private val maxSize = ui.field("Maximum size in MB").apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        private val list = ui.vertical()
        private val options = ui.vertical()
        private val summary = ui.description("")
        private val labels = files.groupingBy { it.quant }.eachCount()

        fun show() {
            if (files.isEmpty()) {
                rows.addView(ui.description("No GGUF speech files found."))
                return
            }
            options.apply {
                visibility = View.GONE
                addView(filter)
                addView(ui.space(8))
                addView(maxSize)
                addView(ui.row("Recognized formats only", trailing = ui.switch(false) {
                    strict = it
                    render()
                }))
                addView(ui.button("Apply filters") {
                    sheet.window?.insetsController?.hide(android.view.WindowInsets.Type.ime())
                    visibility = View.GONE
                    count = 6
                    render()
                })
            }
            rows.addView(ui.section("Downloads").apply {
                addView(ui.button("Filters") {
                    options.visibility = if (options.visibility == View.GONE) View.VISIBLE else View.GONE
                })
            })
            rows.addView(options)
            rows.addView(list)
            rows.addView(ui.space(10))
            rows.addView(summary)
            render()
        }

        private fun currentPage(): List<Artifact> {
            val limit = maxSize.text.toString().toDoubleOrNull()?.times(1_000_000)
            val visible = files.filter { it.path.contains(filter.text.toString().trim(), true) &&
                (limit == null || (it.size != null && it.size <= limit)) }.sortedBy { it.size ?: Long.MAX_VALUE }
            return visible
        }

        private fun pendingFiles() = currentPage().take(count).filter { !it.unsupported && it !in attempted }

        private fun render() {
            list.removeAllViews()
            val visible = currentPage()
            val page = visible.take(count)
            val displayed = page.filter { !strict || it in recognized }
            val card = ui.card()
            for (file in displayed) {
                val reason = if (file.unsupported) "Requires multiple files or a different engine" else rejected[file]
                val title = file.quant?.takeIf { labels[it] == 1 } ?: file.path.removeSuffix(".gguf")
                val button = if (reason != null) null else ui.button("Download", primary = true) {
                    confirm(file)
                }.apply {
                    minimumHeight = ui.px(44)
                    contentDescription = "Download $title, ${modelSize(file.size)}"
                }
                val detail = listOfNotNull(modelSize(file.size), reason).joinToString(" · ")
                card.row(ui.row(title, detail, trailing = button))
            }
            if (displayed.isNotEmpty()) list.addView(card)
            if (visible.size > count) list.addView(ui.button("Show more") { count += 6; render() })
            val pending = pendingFiles()
            summary.text = when {
                strict && pending.isNotEmpty() -> "Looking for recognized formats…"
                displayed.isEmpty() -> "No matches. Try changing your filters."
                else -> "akiHex checks compatibility automatically before installation."
            }
            if (pending.isNotEmpty() && client == null) preview(pending.first())
        }

        // Only inspect a small prefix of displayed files. Never block Download on a network probe.
        private fun preview(file: Artifact) {
            val request = HubClient(File(activity.cacheDir, "hub"), preview = true)
            client = request
            worker = thread(name = "akiHex-preview") {
                val result = runCatching { request.probe(file) }
                activity.runOnUiThread {
                    if (client !== request || !sheet.isShowing || activity.isDestroyed) return@runOnUiThread
                    client = null
                    worker = null
                    attempted.add(file)
                    val error = result.exceptionOrNull()
                    if (error is Gguf.Invalid) rejected[file] = error.message ?: "Unsupported model"
                    if (error is HubError && error.code == 429) attempted.addAll(files)
                    if (result.getOrNull() != null) recognized.add(file)
                    if (strict || error is Gguf.Invalid) render() else {
                        // Keep the button under a finger stable when a preview finishes.
                        pendingFiles().firstOrNull()?.let { preview(it) }
                    }
                }
            }
        }

        private fun confirm(file: Artifact) {
            val title = if ((file.size ?: 0) > 0) "Download ${modelSize(file.size)}?" else "Download model?"
            val prompt = Sheet(activity, ui, title, listOf(
                file.path, "From ${file.id}",
                "Only download files you trust. Your active model stays selected until you switch.",
            ))
            prompt.actions(listOf(ui.button("Cancel") { prompt.dismiss() }), listOf(ui.button("Download", primary = true) {
                prompt.dismiss()
                if (file in rejected) return@button
                stop()
                sheet.dismiss()
                ModelTasks.download(activity, file)
                showModelProgress(activity, ui)
            }))
            prompt.show()
        }
    }
}
