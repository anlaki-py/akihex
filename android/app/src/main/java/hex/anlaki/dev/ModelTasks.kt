package hex.anlaki.dev

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlin.concurrent.thread

/** One file operation at a time, independent of the settings activity's lifetime. */
object ModelTasks {
    private val main = Handler(Looper.getMainLooper())
    private val listeners = mutableSetOf<() -> Unit>()
    var status: String? = null
        private set

    fun listen(listener: () -> Unit) { listeners.add(listener) }
    fun unlisten(listener: () -> Unit) { listeners.remove(listener) }

    private fun report(message: String?) {
        status = message
        listeners.toList().forEach { it() }
    }

    private var transfer: HubClient? = null
    val canCancel get() = transfer != null
    fun cancel() { transfer?.cancel() }

    internal fun download(context: Context, file: Artifact, activate: Boolean = false) {
        if (status != null) return
        val app = context.applicationContext
        val client = HubClient(java.io.File(app.cacheDir, "hub"))
        transfer = client
        start(app, "Downloading") { ModelStore.prepareDownload(app, client, file, activate, it) }
    }

    fun start(context: Context, action: String, prepare: ((Int) -> Unit) -> ModelStore.Candidate) {
        if (status != null) return
        val app = context.applicationContext
        report(action)
        thread(name = "akiHex-model") {
            var last = -1
            val result = runCatching {
                prepare { percent ->
                    if (percent != last) {
                        last = percent
                        main.post { report(if (percent == 100) "Verifying file…" else "$action $percent%") }
                    }
                }
            }
            main.post {
                transfer = null
                result.onFailure {
                    report(null)
                    Toast.makeText(app, it.message ?: "Couldn't read the model", Toast.LENGTH_LONG).show()
                }
                result.onSuccess { candidate ->
                    report("Opening speech model…")
                    Dictation.selectModel(candidate) { error ->
                        candidate.staged?.delete()
                        report(null)
                        val success = if (candidate.activate) "Active model: ${candidate.model.name}"
                            else "Installed. Choose Activate in Speech model to switch."
                        Toast.makeText(app, error ?: success, Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}

/** Keep showing the current phase through checksum verification and native loading. */
internal fun showModelProgress(activity: android.app.Activity, ui: Ui) {
    if (ModelTasks.status == null) return
    val sheet = Sheet(activity, ui, "Speech model")
    val label = ui.title("")
    val bar = android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal)
    val cancel = ui.button("Cancel") { ModelTasks.cancel(); sheet.dismiss() }
    sheet.body.addView(label)
    sheet.body.addView(ui.space(12))
    sheet.body.addView(bar)
    sheet.actions(listOf(cancel), listOf(ui.button("Hide") { sheet.dismiss() }))
    val update: () -> Unit = {
        val status = ModelTasks.status
        if (status == null || activity.isDestroyed) {
            sheet.dismiss()
        } else {
            label.text = status
            val percent = status.substringAfterLast(' ').removeSuffix("%").toIntOrNull()
            bar.isIndeterminate = percent == null
            if (percent != null) bar.progress = percent
            cancel.visibility = if (ModelTasks.canCancel) android.view.View.VISIBLE else android.view.View.GONE
        }
    }
    sheet.setOnDismissListener { ModelTasks.unlisten(update) }
    sheet.show()
    ModelTasks.listen(update)
    update()
}
