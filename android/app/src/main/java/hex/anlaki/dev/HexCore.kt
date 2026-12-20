package hex.anlaki.dev

import org.json.JSONObject

/** Hex's Rust core (android/core): the transcribe.cpp engine and Hex's text steps. */
object HexCore {
    /** The libhexcore build this phone's CPU can run (see build-core.sh). */
    val variant: String = run {
        if (!android.os.Process.is64Bit() || "arm64-v8a" !in android.os.Build.SUPPORTED_64_BIT_ABIS) {
            return@run "base"
        }
        val features = runCatching {
            java.io.File("/proc/cpuinfo").readLines().firstOrNull { it.startsWith("Features") }.orEmpty().split(' ', '\t', ':')
        }.getOrDefault(emptyList())
        when {
            "asimddp" in features && "asimdhp" in features -> "dotprod"
            else -> "base"
        }
    }

    init {
        System.loadLibrary("hexcore_$variant")
    }

    @JvmStatic private external fun nativeLoad(path: String, threads: Int, checkSession: Boolean): Long
    @JvmStatic private external fun nativeFree(handle: Long)
    @JvmStatic private external fun nativeDescribe(handle: Long): String
    @JvmStatic private external fun nativeTranscribe(handle: Long, pcm: FloatArray, settingsJson: String): String
    @JvmStatic private external fun nativeProcess(transcript: String, stepsJson: String): String

    data class Run(val text: String, val audioMs: Long, val inferenceMs: Long)

    /** A loaded model. Calls are serialized by the caller (one worker thread). */
    class Engine internal constructor(private var handle: Long) {
        fun describe(): String = nativeDescribe(handle) + " cpu=$variant"

        /** [pcm] is 16 kHz mono in [-1, 1]. */
        fun transcribe(pcm: FloatArray, settings: JSONObject): Run {
            val json = JSONObject(nativeTranscribe(handle, pcm, settings.toString()))
            return Run(json.getString("text"), json.getLong("audio_ms"), json.getLong("inference_ms"))
        }

        fun close() {
            if (handle != 0L) nativeFree(handle)
            handle = 0L
        }
    }

    fun load(path: String, threads: Int, checkSession: Boolean = false): Engine =
        Engine(nativeLoad(path, threads, checkSession))

    /** Spoken formatting, spoken symbols, filler removal, replacements and optional lowercase output. */
    fun process(transcript: String, steps: JSONObject): String = nativeProcess(transcript, steps.toString())
}
