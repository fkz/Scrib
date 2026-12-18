package org.scrib.transcriber

import org.junit.Assert.*
import org.junit.Test
import org.opentranscribe.api.StreamRequest
import org.opentranscribe.api.TranscriberCapabilities
import org.opentranscribe.api.TranscriptionRequest
import java.io.DataOutputStream
import java.io.File

class ModelInventoryTest {
    private val english = SelectedModel(transcriptionModel("en-only", "English", listOf("en"), false))
    private val multi = SelectedModel(transcriptionModel("multi", "Multi", listOf("de", "en", "es"), true))
    private val inventory = ModelInventory(listOf(english, multi), "en-only")

    @Test fun legacyClientsSeeOnlyDefaultLanguages() {
        val caps = TranscriberCapabilities()
        inventory.publish(caps)
        assertArrayEquals(arrayOf("en"), caps.supportedLanguages)
        assertFalse(caps.autoDetectLanguage)
        assertEquals("en-only", caps.defaultModelId)
        assertEquals("English", caps.modelName)
        assertArrayEquals(arrayOf("de", "en", "es"), caps.allSupportedLanguages)
        assertArrayEquals(arrayOf("de", "en", "es"), caps.models[1].supportedLanguages)
        assertTrue(caps.models[1].autoDetectLanguage)
    }

    @Test fun overrideDoesNotChangeTheDefault() {
        val file = TranscriptionRequest()
        val stream = StreamRequest()
        assertSame(english, inventory.resolve(file.modelId))
        assertSame(english, inventory.resolve(stream.modelId))
        file.modelId = "multi"
        stream.modelId = "multi"
        assertSame(multi, inventory.resolve(file.modelId))
        assertSame(multi, inventory.resolve(stream.modelId))
        assertSame(english, inventory.resolve(null))
    }

    @Test fun unavailableModelsNeverFallBack() {
        for (id in listOf("", "missing", "../model.bin")) {
            assertThrows(ModelNotAvailableException::class.java) { inventory.resolve(id) }
        }
        val empty = ModelInventory(emptyList(), null)
        assertThrows(ModelNotAvailableException::class.java) { empty.resolve(null) }
        val caps = TranscriberCapabilities()
        empty.publish(caps)
        assertFalse(caps.modelReady)
        assertNull(caps.defaultModelId)
        assertNull(caps.allSupportedLanguages)
    }

    @Test fun resultReportsTheSelectedModelAndTimings() {
        val stats = TranscriptionMetrics(audioDurationMs = 1200, decodeMs = 8, modelLoadMs = 17, inferenceMs = 100)
            .stats(inventory.resolve("multi"), 130, 3)
        assertEquals("multi", stats.modelId)
        assertEquals("Multi", stats.modelName)
        assertEquals(130L, stats.elapsedMs)
        assertEquals(1200L, stats.audioDurationMs)
        assertEquals(8L, stats.decodeMs)
        assertEquals(17L, stats.modelLoadMs)
        assertEquals(100L, stats.inferenceMs)
        assertEquals(3, stats.segmentCount)
    }

    private fun header(write: DataOutputStream.() -> Unit): ModelLanguages? {
        val file = File.createTempFile("scrib", ".model")
        try {
            DataOutputStream(file.outputStream()).use(write)
            return ModelLanguages.read(file)
        } finally {
            file.delete()
        }
    }

    private fun DataOutputStream.intLE(i: Int) = writeInt(Integer.reverseBytes(i))
    private fun DataOutputStream.longLE(i: Long) = writeLong(java.lang.Long.reverseBytes(i))
    private fun DataOutputStream.string(s: String) {
        longLE(s.length.toLong())
        writeBytes(s)
    }

    @Test fun readsWhisperLanguagesWithoutLoadingWeights() {
        fun whisper(size: Int) = header { intLE(0x67676d6c); intLE(size) }
        assertEquals(ModelLanguages(listOf("en"), false), whisper(51864))
        assertEquals(99, whisper(51865)?.codes?.size)
        assertTrue(whisper(51865)!!.detect)
        assertEquals("yue", whisper(51866)?.codes?.last())
        assertNull(whisper(1))
    }

    @Test fun readsGgufLanguageMetadataAndSkipsOtherKeys() {
        val metadata = header {
            writeBytes("GGUF")
            intLE(3)
            longLE(0)
            longLE(3)
            string("general.name")
            intLE(8)
            string("Example")
            string("general.languages")
            intLE(9)
            intLE(8)
            longLE(2)
            string("de")
            string("en")
            string("stt.capability.lang_detect")
            intLE(7)
            writeBoolean(true)
        }
        assertEquals(ModelLanguages(listOf("de", "en"), true), metadata)
    }

    @Test fun ignoresTruncatedAndOversizedMetadata() {
        assertNull(header { writeBytes("GGUF") })
        assertNull(header { writeBytes("GGUF"); intLE(3); longLE(0); longLE(Long.MAX_VALUE) })
    }
}
