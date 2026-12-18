package org.scrib.transcriber

import java.io.DataInputStream
import java.io.File
import java.io.IOException

// Read metadata only. Opening every installed recognizer during a Binder query can exhaust RAM.
internal data class ModelLanguages(val codes: List<String>, val detect: Boolean) {
    companion object {
        // Token order from transcribe.cpp/src/arch/whisper/bin_load.cpp. Large v3 adds yue.
        private val whisper = (
            "en zh de es ru ko fr ja pt tr pl ca nl ar sv it id hi fi vi he uk el ms cs ro da hu ta no th ur " +
            "hr bg lt la mi ml cy sk te fa lv bn sr az sl kn et mk br eu is hy ne mn bs kk sq sw gl mr pa " +
            "si km sn yo so af oc ka be tg sd gu am yi lo uz fo ht ps tk nn mt sa lb my bo tl mg as tt haw " +
            "ln ha ba jw su yue"
        ).split(' ')

        fun read(file: File): ModelLanguages? = try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                when (input.intLE()) {
                    0x67676d6c -> when (input.intLE()) {
                        51864 -> ModelLanguages(listOf("en"), false)
                        51865 -> ModelLanguages(whisper.take(99), true)
                        51866 -> ModelLanguages(whisper, true)
                        else -> null
                    }
                    0x46554747 -> input.gguf()
                    else -> null
                }
            }
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

        private fun DataInputStream.intLE() = Integer.reverseBytes(readInt())
        private fun DataInputStream.count(max: Int): Int {
            val value = java.lang.Long.reverseBytes(readLong())
            require(value in 0..max.toLong())
            return value.toInt()
        }

        private fun DataInputStream.string(max: Int): String =
            ByteArray(count(max)).also { readFully(it) }.toString(Charsets.UTF_8)

        // GGUF v2/v3 use length-prefixed key/value pairs. Bound work even for imported files.
        private fun DataInputStream.gguf(): ModelLanguages? {
            if (intLE() !in 2..3) return null
            readLong() // tensor count
            var codes: List<String>? = null
            var detect: Boolean? = null
            var budget = 1_000_000
            repeat(count(4096)) {
                val key = string(256)
                val type = intLE()
                when {
                    key == "general.languages" && type == 9 -> {
                        require(intLE() == 8)
                        codes = List(count(512)) { string(32) }.filter { it.isNotBlank() }
                    }
                    key == "stt.capability.lang_detect" && type == 7 -> detect = readBoolean()
                    else -> {
                        val element = if (type == 9) intLE() else type
                        val n = if (type == 9) count(budget) else 1
                        budget -= n
                        require(budget >= 0)
                        if (element == 8) {
                            repeat(n) { skipValue(count(16 * 1024 * 1024)) }
                        } else {
                            val size = when (element) {
                                0, 1, 7 -> 1
                                2, 3 -> 2
                                4, 5, 6 -> 4
                                10, 11, 12 -> 8
                                else -> return null
                            }
                            skipValue(size * n)
                        }
                    }
                }
                if (codes != null && detect != null) return ModelLanguages(codes.orEmpty(), detect == true)
            }
            return ModelLanguages(codes.orEmpty(), detect == true)
        }

        private fun DataInputStream.skipValue(bytes: Int) {
            require(skipBytes(bytes) == bytes)
        }
    }
}
