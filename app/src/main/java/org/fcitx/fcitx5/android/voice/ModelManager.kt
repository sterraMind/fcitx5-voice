package org.fcitx.fcitx5.android.voice

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

internal data class ResolvedModel(
    val definition: CatalogModel,
    val files: Map<String, String>,
)

internal class ModelManager(private val context: Context) {
    private val modelsRoot = File(context.filesDir, MODELS_DIRECTORY)
    private val customManifestsRoot = File(modelsRoot, CUSTOM_MANIFESTS_DIRECTORY)

    fun installedAsrModels(): List<CatalogModel> =
        BundledModels.ASR_MODELS.mapNotNull { model ->
            runCatching { installBundled(model).definition }
                .onFailure { Log.w(TAG, "MODEL_INSTALL_FAILED id=${model.id}", it) }
                .getOrNull()
        } + customManifests().map { it.definition }

    fun isInstalled(definition: CatalogModel): Boolean =
        verify(definition, modelDirectory(definition.id))

    fun installBundled(definition: CatalogModel): ResolvedModel {
        require(definition.isBundled && definition.assetDir != null) {
            "Model ${definition.id} is not a bundled asset model"
        }
        if (isInstalled(definition)) return resolve(definition)
        val staging = stagingDirectory(definition.id)
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Cannot create staging directory for ${definition.id}" }
        try {
            definition.files.forEach { (key, relativePath) ->
                copyAsset("${definition.assetDir}/$relativePath", File(staging, relativePath))
            }
            check(verify(definition, staging)) { "Checksum verification failed for ${definition.id}" }
            replaceInstalledDirectory(definition.id, staging)
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
        return resolve(definition)
    }

    fun resolve(definition: CatalogModel): ResolvedModel {
        val directory = modelDirectory(definition.id)
        check(verify(definition, directory)) {
            "Model ${definition.id} is not installed or failed verification"
        }
        return ResolvedModel(
            definition = definition,
            files = definition.files.mapValues { (_, relativePath) ->
                File(directory, relativePath).absolutePath
            },
        )
    }

    fun resolve(id: String): ResolvedModel {
        BundledModels.ASR_MODELS.firstOrNull { it.id == id }?.let { return installBundled(it) }
        BundledModels.PUNCTUATION.takeIf { it.id == id }?.let { return installBundled(it) }
        customManifests().firstOrNull { it.definition.id == id }?.let { manifest ->
            return resolve(manifest.definition)
        }
        error("Unknown model id: $id")
    }

    fun punctuationModel(): ResolvedModel = installBundled(BundledModels.PUNCTUATION)

    fun uninstall(id: String) {
        val directory = modelDirectory(id)
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IllegalStateException("Cannot delete model $id")
        }
        customManifestFile(id).takeIf(File::exists)?.delete()
    }

    /** Imports a user-supplied ZIP containing `manifest.json` and the model files it declares. */
    fun importZip(uri: Uri): CatalogModel {
        val input = context.contentResolver.openInputStream(uri)
            ?: throw FileNotFoundException("Cannot open selected model package")
        val manifestJson = StringBuilder()
        val staging = stagingDirectory("import-${System.currentTimeMillis()}")
        staging.deleteRecursively()
        check(staging.mkdirs()) { "Cannot create import staging directory" }
        var totalBytes = 0L
        try {
            ZipInputStream(input.buffered()).use { zip ->
                val entry = generateSequence { zip.nextEntry }
                var foundManifest = false
                entry.forEach { item ->
                    if (item.isDirectory) return@forEach
                    val name = item.name.substringAfterLast('/')
                    if (name == "manifest.json" && !foundManifest) {
                        check(item.size <= MAX_MANIFEST_BYTES) { "manifest.json is too large" }
                        manifestJson.append(String(readEntryBytes(zip, item.size.toInt()), Charsets.UTF_8))
                        foundManifest = true
                        return@forEach
                    }
                    CustomModelManifest.validateRelativePath(item.name)
                    check(item.size <= MAX_FILE_BYTES) { "Model file is too large: ${item.name}" }
                    val copiedBytes = copyZipEntry(zip, item, staging, MAX_TOTAL_BYTES - totalBytes)
                    totalBytes += copiedBytes
                    check(totalBytes <= MAX_TOTAL_BYTES) { "Model package exceeds the size limit" }
                }
                check(foundManifest) { "Model package is missing manifest.json" }
            }
            val manifest = CustomModelManifest.parse(manifestJson.toString())
            val definition = manifest.definition
            check(BundledModels.ASR_MODELS.none { it.id == definition.id }) {
                "Custom model id conflicts with a bundled model"
            }
            check(verify(definition, staging, manifest.checksums)) {
                "Imported model ${definition.id} failed checksum verification"
            }
            replaceInstalledDirectory(definition.id, staging)
            customManifestsRoot.mkdirs()
            customManifestFile(definition.id).writeText(manifestJson.toString())
            Log.i(TAG, "MODEL_IMPORT_SUCCESS id=${definition.id} family=${definition.family}")
            return definition
        } catch (error: Throwable) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun customManifests(): List<CustomModelManifest> {
        if (!customManifestsRoot.isDirectory) return emptyList()
        return customManifestsRoot.listFiles { file -> file.extension == "json" }
            .orEmpty()
            .mapNotNull { file ->
                runCatching { CustomModelManifest.parse(file.readText()) }
                    .onFailure { Log.w(TAG, "Invalid custom model manifest: ${file.name}", it) }
                    .getOrNull()
            }
            .filter { isInstalled(it.definition) }
    }

    private fun customManifestFile(id: String): File = File(customManifestsRoot, "$id.json")

    private fun modelDirectory(id: String): File = File(modelsRoot, id)

    private fun stagingDirectory(suffix: String): File = File(modelsRoot, ".staging-$suffix")

    private fun verify(definition: CatalogModel, directory: File): Boolean =
        verify(definition, directory, definition.checksums)

    private fun verify(
        definition: CatalogModel,
        directory: File,
        checksums: Map<String, String>,
    ): Boolean {
        if (!directory.isDirectory) return false
        return definition.files.all { (key, relativePath) ->
            val file = File(directory, relativePath)
            val expected = checksums[key]
            file.isFile && file.length() > 0 && (expected == null || ModelChecksum.matches(file, expected))
        }
    }

    private fun replaceInstalledDirectory(id: String, staging: File) {
        val target = modelDirectory(id)
        target.deleteRecursively()
        modelsRoot.mkdirs()
        check(staging.renameTo(target)) { "Cannot install model $id" }
        target.walkTopDown().filter(File::isFile).forEach { it.setReadOnly() }
    }

    private fun readEntryBytes(zip: ZipInputStream, expectedSize: Int): ByteArray {
        val output = ByteArrayOutputStream(expectedSize.coerceAtLeast(0))
        val buffer = ByteArray(BUFFER_SIZE)
        while (true) {
            val count = zip.read(buffer)
            if (count < 0) break
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    private fun copyZipEntry(
        zip: ZipInputStream,
        item: java.util.zip.ZipEntry,
        staging: File,
        remainingBytes: Long,
    ): Long {
        val destination = File(staging, item.name)
        destination.parentFile?.mkdirs()
        var copiedBytes = 0L
        destination.outputStream().buffered().use { output ->
            val buffer = ByteArray(BUFFER_SIZE)
            while (true) {
                val count = zip.read(buffer)
                if (count < 0) break
                copiedBytes += count
                check(copiedBytes <= MAX_FILE_BYTES) { "Model file is too large: ${item.name}" }
                check(copiedBytes <= remainingBytes) { "Model package exceeds the size limit" }
                output.write(buffer, 0, count)
            }
        }
        return copiedBytes
    }

    private fun copyAsset(assetPath: String, destination: File) {
        destination.parentFile?.mkdirs()
        try {
            context.assets.open(assetPath).use { input ->
                destination.outputStream().buffered().use(input::copyTo)
            }
        } catch (error: Exception) {
            throw FileNotFoundException("Model asset is missing: $assetPath").apply {
                initCause(error)
            }
        }
    }

    private companion object {
        const val TAG = "FCITX5-SENSEVOICE"
        const val MODELS_DIRECTORY = "models"
        const val CUSTOM_MANIFESTS_DIRECTORY = "custom-manifests"
        const val BUFFER_SIZE = 64 * 1024
        const val MAX_MANIFEST_BYTES = 64L * 1024
        const val MAX_FILE_BYTES = 2048L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 4096L * 1024 * 1024
    }
}

internal object ModelChecksum {
    fun matches(file: File, expectedSha256: String): Boolean = sha256(file) == expectedSha256

    fun sha256(file: File): String? {
        if (!file.isFile) return null
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().buffered().use { input ->
            val buffer = ByteArray(CHECKSUM_BUFFER_SIZE)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private const val CHECKSUM_BUFFER_SIZE = 1024 * 1024
}
