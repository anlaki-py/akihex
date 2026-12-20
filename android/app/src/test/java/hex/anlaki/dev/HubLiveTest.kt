package hex.anlaki.dev

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HubLiveTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun discoverProbeResumeAndCheck() {
        assumeTrue(System.getenv("AKIHEX_HUB_TEST") == "1")
        val id = "kuln4/ziryab-lite"
        val hub = HubClient(folder.newFolder())
        val search = Search("Ziryab Lite 0.6B", "", emptyList())
        search.load(hub::page)
        assertTrue(search.notice, search.results().any { it.id == id })
        val model = repo(JSONObject(hub.page("$HUB/api/models/$id").body))!!
        val sha = requireNotNull(model.sha)
        val tree = JSONArray(hub.page("$HUB/api/models/$id/tree/$sha?recursive=true&expand=false").body)
        val files = (0 until tree.length()).mapNotNull { treeFile(tree.getJSONObject(it), id, sha) }
        assertEquals("parakeet", hub.probe(ModelStore.builtin))
        for (quant in listOf("Q8_0", "Q4_K_M")) {
            val file = files.single { it.quant == quant }
            assertEquals("qwen3_asr", hub.probe(file))
            if (quant == "Q4_K_M") {
                val part = folder.newFile()
                hub.request(file.url, "0-262143") { response ->
                    part.writeBytes(response.inputStream.use { it.bounded(262144) })
                }
                assertNotNull(file.hash)
                assertEquals(file.hash, hub.download(file, part) {})
                assertEquals(file.size, part.length())
                assertEquals("qwen3_asr", part.inputStream().buffered().use { Gguf.inspect(it, part.length()) })
            }
        }
    }
}
