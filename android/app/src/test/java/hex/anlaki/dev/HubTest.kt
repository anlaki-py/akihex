package hex.anlaki.dev

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class HubTest {
    private fun fixture(name: String) = javaClass.getResource("/hub/$name")!!.readText()
    private val id = "kuln4/ziryab-lite"
    private val sha = "795391ff83be9ca02376912ba37ae25d7b659f27"

    @Test fun untaggedCommunityModelAcrossSearchLanes() {
        for (query in listOf("", "ZiRyAb", "Ziryab Lite 0.6B", "Darija", id, "$HUB/$id")) {
            val search = Search(query, "", emptyList())
            search.load { url ->
                when {
                    url.endsWith("/$id") -> HubPage(fixture("info.json"))
                    url.endsWith("search=ziryab") || "filter=ary" in url || "filter=gguf" in url -> HubPage(fixture("targeted.json"))
                    else -> HubPage("[]")
                }
            }
            assertEquals("query=$query ${search.notice}", 1, search.results().size)
            val result = search.results().single()
            assertEquals(id, result.id)
            assertFalse(result.declared)
            assertTrue("ary" in result.languages)
            assertEquals("mit", result.license)
        }
        val entries = JSONArray(fixture("tree.json"))
        val files = (0 until entries.length()).mapNotNull { treeFile(entries.getJSONObject(it), id, sha) }
        assertEquals(listOf("Q4_K_M","Q8_0"), files.map { it.quant })
        assertEquals(listOf(589560608L, 850423584L), files.map { it.size })
        assertTrue(files.all { it.hash?.length == 64 && it.url.startsWith("$HUB/$id/resolve/$sha/gguf/") })
    }

    @Test fun safeInputsAndIncompleteMetadata() {
        assertEquals("ar", languageCode("العربية"))
        assertEquals("ary", languageCode("Moroccan Arabic"))
        assertNull(repo(JSONObject("""{"id":"x/y","gated":"auto"}""")))
        assertNull(repo(JSONObject("""{"id":"x/y","pipeline_tag":"audio-classification"}""")))
        assertNull(repo(JSONObject("""{"id":"x/y","pipeline_tag":"text-generation"}""")))
        assertEquals("x/y", repo(JSONObject("""{"modelId":"x/y","tags":null}"""))!!.id)
        for (url in listOf("https://evil.test/a/b","../x","$HUB/owner/%2e%2e")) {
            assertThrows(IllegalArgumentException::class.java) { directId(url) }
        }
        assertThrows(IllegalArgumentException::class.java) { Artifact(id, sha, "../bad.gguf", null, null) }
        assertTrue(Artifact(id, sha, "a-00001-of-00003.GGUF", null, null).unsupported)
        assertTrue(Artifact(id, sha, "mmproj-model.gguf", null, null).unsupported)
    }

    @Test fun linksAndPagination() {
        val start = "$HUB/api/models"
        val link = fixture("broad.headers").lineSequence().first { it.startsWith("link:") }
        val next = nextLink("<$start>; rel=prev, $link", start)!!
        assertTrue(next.startsWith("$start?") && "cursor=" in next)
        assertNull(nextLink(null, start))
        assertThrows(IllegalArgumentException::class.java) { nextLink("<https://bad.test/api/models>; rel=next", start) }
        val lane = Pages(start)
        lane.read { HubPage("[]", next) }
        lane.read { assertEquals(next, it); HubPage("[]", next) }
        assertTrue(lane.partial)
        assertNull(lane.next)
        val search = Search("", "", emptyList())
        search.load { if ("filter=gguf" in it) HubPage(fixture("targeted.json")) else throw HubError(503,"Unavailable") }
        assertEquals(id, search.results().single().id)
        assertTrue(search.notice.contains("Incomplete"))
    }

    @Test fun cancellationAndRateLimitsStopRequests() {
        val client = HubClient(java.io.File("unused"))
        client.cancel()
        assertThrows(InterruptedException::class.java) { client.page("$HUB/api/models") }
        var calls = 0
        val search = Search("", "", starterModels)
        search.load { calls++; throw HubError(429, "Slow down") }
        assertEquals(1, calls)
        assertTrue(search.notice.contains("Slow down"))
        assertTrue(search.results().any { it.id == ModelStore.builtin.id })
    }

    @Test fun invalidJsonAndMissingSize() {
        val search = Search("random", "", emptyList())
        search.load { HubPage("invalid") }
        assertTrue(search.notice.contains("Incomplete"))
        val file = treeFile(JSONObject("""{"type":"file","path":"models/a b.GGUF","oid":"unused"}"""), id, sha)!!
        assertNull(file.size)
        assertNull(file.hash)
        assertTrue(file.url.endsWith("models/a%20b.GGUF"))
    }

    @Test fun sizesUseDecimalMegabytes() {
        assertEquals("589.6 MB", modelSize(589560608))
        assertEquals("850.4 MB", modelSize(850423584))
        assertEquals("1,250 MB", modelSize(1250000000))
        assertEquals("Size unknown", modelSize(null))
        assertEquals("<0.1 MB", modelSize(1))
    }

    @Test fun rangesAndLimits() {
        assertEquals(10L, transferLength(200, null, 5, 10, 10))
        assertEquals(5L, transferLength(206, "bytes 5-9/10", 5, 10, 5))
        assertThrows(IllegalStateException::class.java) { transferLength(206, "bytes 5-9/10", 5, 10, 4) }
        assertEquals(5L, checkRange("bytes 5-9/10", 5, null, 10))
        assertThrows(IllegalStateException::class.java) { checkRange("bytes 0-9/10", 5, null, 10) }
        assertThrows(IllegalStateException::class.java) { checkRange("bytes 5-9/10", 5, null, 11) }
        assertThrows(IllegalStateException::class.java) { ByteArray(101).inputStream().bounded(100) }
    }

    @Test fun inspectActualDirectoryRatherThanTags() {
        fun model(arch: String, offset: Long = 0, count: Long = 1): ByteArray {
            val buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
            fun field(value: String) { buf.putLong(value.length.toLong()).put(value.toByteArray()) }
            buf.put("GGUF".toByteArray()).putInt(3).putLong(count).putLong(1)
            field("general.architecture")
            buf.putInt(8)
            field(arch)
            field("tensor")
            return buf.putInt(1).putLong(1).putInt(0).putLong(offset).array()
        }
        val prefix = model("qwen3_asr").copyOf(80)
        assertEquals("qwen3_asr", Gguf.architecture(prefix.inputStream()))
        assertThrows(java.io.EOFException::class.java) { Gguf.inspect(prefix.inputStream(), 256) }
        assertNull(Gguf.architecture(prefix.copyOf(40).inputStream()))
        assertThrows(Gguf.Invalid::class.java) { Gguf.architecture(model("deepseek2").inputStream()) }
        assertEquals("qwen3_asr", Gguf.inspect(model("qwen3_asr").inputStream(),256))
        for (bytes in listOf(model("deepseek2"), model("silero_vad"), model("parakeet", 256),
                model("whisper", count = Long.MAX_VALUE), ByteArray(48))) {
            assertThrows(Gguf.Invalid::class.java) { Gguf.inspect(bytes.inputStream(),256) }
        }
    }
}
