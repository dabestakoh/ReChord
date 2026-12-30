package com.music.bitchord.data.skin

import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

/** A `.rechordskin` read into memory: its checked spec, and only the files that spec names. */
class SkinPackage(val spec: SkinSpec, val json: ByteArray, val files: Map<String, ByteArray>) {

    companion object {
        const val SPEC_FILE = "skin.json"
        const val MAX_PACKED_BYTES = 12L * 1024 * 1024
        const val MAX_UNPACKED_BYTES = 24L * 1024 * 1024
        const val MAX_SPEC_BYTES = 64L * 1024
        const val MAX_ENTRIES = 16

        private val format = Json { ignoreUnknownKeys = true }

        /** Reads and checks `skin.json` on its own, as an already unpacked skin has it. */
        fun parseSpec(json: ByteArray): SkinSpec {
            val spec = try {
                format.decodeFromString<SkinSpec>(json.decodeToString().removePrefix("\uFEFF"))
            } catch (e: SerializationException) {
                throw SkinException(SkinProblem.NOT_A_SKIN, SPEC_FILE, e)
            } catch (e: IllegalArgumentException) {
                throw SkinException(SkinProblem.NOT_A_SKIN, SPEC_FILE, e)
            }
            return SkinValidator.validate(spec)
        }

        /**
         * Reads a package from an untrusted [input]. Every limit is on the bytes that actually come out, never on
         * what the zip's own headers claim. Throws [SkinException].
         */
        fun read(input: InputStream): SkinPackage {
            val entries = LinkedHashMap<String, ByteArray>()
            try {
                ZipInputStream(CappedStream(input, MAX_PACKED_BYTES)).use { zip ->
                    var count = 0
                    var unpacked = 0L
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        if (++count > MAX_ENTRIES) throw SkinException(SkinProblem.TOO_LARGE)
                        val limit = if (entry.name == SPEC_FILE) MAX_SPEC_BYTES else MAX_UNPACKED_BYTES
                        val bytes = zip.readCapped(minOf(limit, MAX_UNPACKED_BYTES - unpacked))
                        unpacked += bytes.size
                        if (entry.isDirectory) continue
                        // A path out of the folder is never honest, so it sinks the package and not just the entry.
                        if (entry.name.startsWith("/") || '\\' in entry.name || entry.name.split('/').any { it == ".." }) {
                            throw SkinException(SkinProblem.NOT_A_SKIN, entry.name.take(80))
                        }
                        if (entries.put(entry.name, bytes) != null) throw SkinException(SkinProblem.NOT_A_SKIN, entry.name.take(80))
                    }
                }
            } catch (e: IOException) {
                throw SkinException(SkinProblem.NOT_A_SKIN, cause = e)
            } catch (e: IllegalArgumentException) {
                // Entry names that aren't valid text.
                throw SkinException(SkinProblem.NOT_A_SKIN, cause = e)
            }
            val json = entries[SPEC_FILE] ?: throw SkinException(SkinProblem.NOT_A_SKIN, SPEC_FILE)
            val spec = parseSpec(json)
            // What the spec doesn't name (a Mac's __MACOSX folder, a readme) goes no further than this.
            val files = spec.files.associateWith { entries[it] ?: throw SkinException(SkinProblem.MISSING_FILE, it) }
            return SkinPackage(spec, json, files)
        }

        private fun InputStream.readCapped(limit: Long): ByteArray {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = read(buffer)
                if (read < 0) return out.toByteArray()
                if (out.size() + read > limit) throw SkinException(SkinProblem.TOO_LARGE)
                out.write(buffer, 0, read)
            }
        }
    }

    private class CappedStream(input: InputStream, private var left: Long) : FilterInputStream(input) {
        override fun read(): Int = super.read().also { if (it >= 0) spend(1) }
        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { if (it > 0) spend(it) }

        private fun spend(bytes: Int) {
            left -= bytes
            if (left < 0) throw SkinException(SkinProblem.TOO_LARGE)
        }
    }
}
