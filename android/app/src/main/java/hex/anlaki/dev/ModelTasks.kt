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
                        main.post { report("$action $percent%") }
                    }
                }
            }
            main.post {
                result.onFailure {
                    report(null)
                    Toast.makeText(app, it.message ?: "Couldn't read the model", Toast.LENGTH_LONG).show()
                }
                result.onSuccess { candidate ->
                    report("Checking speech model…")
                    Dictation.selectModel(candidate) { error ->
                        candidate.staged?.delete()
                        report(null)
                        Toast.makeText(app, error ?: "Active model: ${candidate.model.name}", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }
}
