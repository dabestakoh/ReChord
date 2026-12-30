package com.music.bitchord.data.skin

import java.io.File
import java.io.IOException
import java.util.UUID

/**
 * The installed skins on disk, one folder each under [root]. A skin is written beside its place and renamed into
 * it, so one that was interrupted is never found half there.
 */
internal class SkinFiles(private val root: File) {

    fun folder(id: String): File? = File(root, id).takeIf { SkinValidator.isValidId(id) && File(it, SkinPackage.SPEC_FILE).isFile }

    fun ids(): List<String> = root.list().orEmpty().filter { folder(it) != null }.sorted()

    /** Replaces any skin already under the same id. */
    fun install(skin: SkinPackage): File {
        root.mkdirs()
        val staged = File(root, "$STAGED${UUID.randomUUID()}")
        val target = File(root, skin.spec.id)
        val replaced = File(root, "$REPLACED${skin.spec.id}")
        try {
            if (!staged.mkdirs()) throw IOException("Couldn't create ${staged.name}")
            skin.files.forEach { (path, bytes) ->
                File(staged, path).apply { parentFile?.mkdirs() }.writeBytes(bytes)
            }
            File(staged, SkinPackage.SPEC_FILE).writeBytes(skin.json)
            replaced.deleteRecursively()
            if (target.exists() && !target.renameTo(replaced)) throw IOException("Couldn't replace ${target.name}")
            if (!staged.renameTo(target)) {
                replaced.renameTo(target)
                throw IOException("Couldn't move ${staged.name} into place")
            }
            replaced.deleteRecursively()
        } finally {
            staged.deleteRecursively()
        }
        return target
    }

    fun remove(id: String) {
        folder(id)?.deleteRecursively()
    }

    /** Tidies up after a process that died mid-install: the old copy goes back if the new one never landed. */
    fun recover() {
        root.listFiles().orEmpty().forEach { file ->
            when {
                file.name.startsWith(STAGED) -> file.deleteRecursively()
                file.name.startsWith(REPLACED) -> {
                    val target = File(root, file.name.removePrefix(REPLACED))
                    if (target.exists() || !file.renameTo(target)) file.deleteRecursively()
                }
            }
        }
    }

    // A leading dot can't be an id, so neither is ever taken for a skin.
    private companion object {
        const val STAGED = ".tmp-"
        const val REPLACED = ".old-"
    }
}
