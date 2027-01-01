package io.github.sterramind.voxstroke

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.security.MessageDigest
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

internal data class ResolvedModel(
    val definition: CatalogModel,
    val files: Map<String, String>,
    /** Assets-root directory when [files] holds asset-relative paths; null for filesystem models. */
    val assetRoot: String? = null,
)

internal class ModelManager(private val context: Context) {
    private val modelsRoot = File(context.filesDir, MODELS_DIRECTORY)
    private val customManifestsRoot = File(modelsRoot, CUSTOM_MANIFESTS_DIRECTORY)
    private val modelStatePrefs = context.getSharedPreferences(MODEL_STATE_PREFS, Context.MODE_PRIVATE)

    fun installedAsrModels(): List<CatalogModel> =
        BundledModels.ASR_MODELS.filter { model -> !isDisabled(model.id) }
            .filter { model ->
                runCatching { verifyAssets(model) }
                    .onFailure { Log.w(TAG, "MODEL_ASSET_VERIFY_FAILED id=${model.id}", it) }
                    .getOrDefault(false)
            } + customManifests().map { it.definition }

    /** True when the user uninstalled this model; bundled models stay inside the APK and can be [restore]d. */
    fun isDisabled(id: String): Boolean = modelStatePrefs.getBoolean(disabledKey(id), false)

    fun isInstalled(definition: CatalogModel): Boolean =
        if (isDisabled(definition.id)) {
            false
        } else if (definition.isBundled && definition.assetDir != null) {
            runCatching { verifyAssets(definition) }.getOrDefault(false)
        } else {
            verify(definition, modelDirectory(definition.id))
        }

    fun resolve(definition: CatalogModel): ResolvedModel {
        val assetDir = definition.assetDir
        if (definition.isBundled && assetDir != null) {
            check(!isDisabled(definition.id)) {
                "Bundled model ${definition.id} was uninstalled by the user"
            }
            check(verifyAssets(definition)) {
                "Bundled model ${definition.id} failed asset verification"
            }
            return ResolvedModel(
                definition = definition,
                files = definition.files.mapValues { (_, relativePath) ->
                    ModelAssetPaths.relativePath(assetDir, relativePath)
                },
                assetRoot = assetDir,
            )
        }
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
        BundledModels.ASR_MODELS.firstOrNull { it.id == id }?.let { return resolve(it) }
        BundledModels.PUNCTUATION.takeIf { it.id == id }?.let { return resolve(it) }
        customManifests().firstOrNull { it.definition.id == id }?.let { manifest ->
            return resolve(manifest.definition)
        }
        error("Unknown model id: $id")
    }

    fun punctuationModel(): ResolvedModel = resolve(BundledModels.PUNCTUATION)

    /**
     * One entry point for every model id. Bundled models cannot leave the APK, so uninstalling
     * them removes any private copy and records a disabled flag that [installedAsrModels] and
     * [resolve] honour until [restore] is called. Downloaded models are deleted for good.
     */
    fun uninstall(id: String) {
        val bundled = bundledDefinition(id)
        val directory = modelDirectory(id)
        if (directory.exists() && !directory.deleteRecursively()) {
            throw IllegalStateException("Cannot delete model $id")
        }
        customManifestFile(id).takeIf(File::exists)?.delete()
        if (bundled != null) {
            modelStatePrefs.edit().putBoolean(disabledKey(id), true).apply()
        }
        Log.i(TAG, "MODEL_UNINSTALL id=$id bundled=${bundled != null}")
    }

    /** Re-enables a bundled model the user uninstalled; its files never left the APK assets. */
    fun restore(id: String): CatalogModel {
        val bundled = bundledDefinition(id)
            ?: throw IllegalArgumentException("Only bundled models can be restored: $id")
        modelStatePrefs.edit().remove(disabledKey(id)).apply()
        Log.i(TAG, "MODEL_RESTORE id=$id")
        return bundled
    }

    /**
     * Model id the settings fall back to when the active model disappears (deleted,
     * corrupted or uninstalled): the bundled default while it is usable, else the first
     * installed model. When neither is usable the bundled default is restored, so the
     * IME always ends up with a loadable model.
     */
    fun fallbackAsrModelId(): String {
        val bundled = BundledModels.ASR_MODELS.first()
        val bundledUsable =
            !isDisabled(bundled.id) && runCatching { verifyAssets(bundled) }.getOrDefault(false)
        if (bundledUsable) return bundled.id
        customManifests().firstOrNull()?.let { return it.definition.id }
        if (isDisabled(bundled.id)) restore(bundled.id)
        return bundled.id
    }

    private fun bundledDefinition(id: String): CatalogModel? =
        BundledModels.ASR_MODELS.firstOrNull { it.id == id }
            ?: BundledModels.PUNCTUATION.takeIf { it.id == id }

    private fun disabledKey(id: String): String = DISABLED_KEY_PREFIX + id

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

    /**
     * Verifies the bundled model files streamed straight from the APK assets without copying
     * them to private storage. The result is cached in SharedPreferences keyed by the app
     * version code and the asset path set, so the bundled weights are hashed once per app
     * version instead of on every engine initialization.
     */
    private fun verifyAssets(definition: CatalogModel): Boolean {
        val assetDir = definition.assetDir ?: return false
        val cacheKey = assetVerificationCacheKey(definition)
        val prefs = context.getSharedPreferences(ASSET_VERIFICATION_PREFS, Context.MODE_PRIVATE)
        if (prefs.getString(cacheKey, null) == ASSET_VERIFICATION_MARKER) return true
        val verified = definition.files.all { (key, relativePath) ->
            val assetPath = ModelAssetPaths.relativePath(assetDir, relativePath)
            runCatching {
                context.assets.open(assetPath).use { input ->
                    ModelChecksum.matches(input, definition.checksums[key])
                }
            }.onFailure {
                Log.w(TAG, "MODEL_ASSET_VERIFY_FAILED id=${definition.id} path=$assetPath", it)
            }.getOrDefault(false)
        }
        if (verified) {
            prefs.edit().putString(cacheKey, ASSET_VERIFICATION_MARKER).apply()
        }
        return verified
    }

    private fun assetVerificationCacheKey(definition: CatalogModel): String {
        val assetDir = definition.assetDir
            ?: error("Model ${definition.id} has no asset directory")
        val paths = definition.files.values.sorted().joinToString("|") {
            ModelAssetPaths.relativePath(assetDir, it)
        }
        val versionCode = BuildConfig.VERSION_CODE
        return "asset_checksum_verified_v${versionCode}_${definition.id}_$paths"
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

    private companion object {
        const val TAG = "Voxstroke"
        const val MODELS_DIRECTORY = "models"
        const val CUSTOM_MANIFESTS_DIRECTORY = "custom-manifests"
        const val ASSET_VERIFICATION_PREFS = "model_asset_verification"
        const val ASSET_VERIFICATION_MARKER = "verified"
        const val MODEL_STATE_PREFS = "model_state"
        const val DISABLED_KEY_PREFIX = "disabled_"
        const val BUFFER_SIZE = 64 * 1024
        const val MAX_MANIFEST_BYTES = 64L * 1024
        const val MAX_FILE_BYTES = 2048L * 1024 * 1024
        const val MAX_TOTAL_BYTES = 4096L * 1024 * 1024
    }
}

/** Pure path helpers for models that live inside the APK assets (no Android types, JVM-testable). */
internal object ModelAssetPaths {
    /**
     * Joins an assets-root directory with a catalog-relative path, e.g. `models/sensevoice` + `tokens.txt`.
     * Leading slashes on either part are trimmed so the result is always a clean assets-relative path
     * (never a leading `/` and never escaping the asset directory via `..`).
     */
    fun relativePath(assetDir: String, relativePath: String): String {
        val dir = assetDir.trim().trim('/')
        val rel = relativePath.trim().trimStart('/')
        return if (rel.isEmpty()) dir else "$dir/$rel"
    }
}

internal object ModelChecksum {
    fun matches(file: File, expectedSha256: String): Boolean = sha256(file) == expectedSha256

    fun matches(input: InputStream, expectedSha256: String?): Boolean {
        val actual = sha256(input) ?: return false
        return expectedSha256 == null || actual == expectedSha256
    }

    fun sha256(file: File): String? {
        if (!file.isFile) return null
        return file.inputStream().buffered().use { input -> sha256(input) }
    }

    /** Hashes a stream; returns null when the stream holds no bytes at all (length check). */
    fun sha256(input: InputStream): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(CHECKSUM_BUFFER_SIZE)
        var totalBytes = 0L
        while (true) {
            val count = input.read(buffer)
            if (count < 0) break
            if (count > 0) {
                totalBytes += count
                digest.update(buffer, 0, count)
            }
        }
        if (totalBytes == 0L) return null
        return digest.digest().joinToString("") { byte -> "%02x".format(byte) }
    }

    private const val CHECKSUM_BUFFER_SIZE = 1024 * 1024
}
