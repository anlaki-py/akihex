package hex.anlaki.dev

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SpeechModelTest {
    @get:Rule val folder = TemporaryFolder()

    private fun document(version: Int = 3, tensors: Long = 1) = ByteBuffer.allocate(64)
        .order(ByteOrder.LITTLE_ENDIAN).put("GGUF".toByteArray()).putInt(version)
        .putLong(tensors).putLong(1L).array()

    @Test fun rejectInvalidOrPartialDocuments() {
        val part = folder.newFile()
        for (bytes in listOf(ByteArray(10), ByteArray(64), document(1), document(4), document(tensors = 0))) {
            assertThrows(Exception::class.java) { copyGguf(bytes.inputStream(), part, null) {} }
        }
        assertThrows(IllegalStateException::class.java) { copyGguf(document().inputStream(), part, 128L) {} }
    }

    @Test fun copyUnknownSizeAndDetectChangedContent() {
        val original = document()
        val file = folder.newFile()
        val digest = copyGguf(original.inputStream(), file, null) {}
        assertArrayEquals(original, file.readBytes())
        assertEquals(original.inputStream().sha256(), digest)
        val model = SpeechModel(file, "test", digest)
        assertFalse(model.verified())
        assertTrue(model.verify())
        assertTrue(model.verified())
        file.appendText("changed")
        assertFalse(model.verified())
        assertFalse(model.verify())
        model.delete()
        assertFalse(file.exists())
    }

    @Test fun contentIdentifiesDuplicateImports() {
        val bytes = document(2)
        val first = copyGguf(bytes.inputStream(), folder.newFile(), 64L) {}
        val second = copyGguf(bytes.inputStream(), folder.newFile(), null) {}
        assertEquals(first, second)
    }
}
