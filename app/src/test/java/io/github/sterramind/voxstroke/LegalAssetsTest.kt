package io.github.sterramind.voxstroke

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Ensures bundled legal assets required for public release stay present.
 *
 * @author stormrise
 * @date 2026/09/29
 */
class LegalAssetsTest {
    @Test
    fun requiredLegalAssetsExist() {
        val root = projectRoot()
        REQUIRED_ASSETS.forEach { relativePath ->
            assertTrue(
                "Missing legal asset: $relativePath",
                Files.isRegularFile(root.resolve(relativePath)),
            )
        }
    }

    @Test
    fun privacyDocumentsDiscloseOptionalNetworkFeatures() {
        val root = projectRoot()
        val docs: Map<String, String> = PRIVACY_DOCS.associate { relativePath ->
            relativePath to String(
                Files.readAllBytes(root.resolve(relativePath)),
                Charsets.UTF_8,
            ).lowercase()
        }
        REQUIRED_DISCLOSURES.forEach { (path, phrase) ->
            assertTrue(
                "$path must disclose optional network features: $phrase",
                docs.getValue(path).contains(phrase.lowercase()),
            )
        }
        FORBIDDEN_STALE_CLAIMS.forEach { phrase ->
            docs.forEach { (path, content) ->
                assertFalse(
                    "$path still contains the contradicted claim: $phrase",
                    content.contains(phrase.lowercase()),
                )
            }
        }
    }

    private fun projectRoot(): Path {
        var current = Paths.get("").toAbsolutePath()
        while (current != null) {
            if (Files.isRegularFile(current.resolve("app/build.gradle.kts"))) return current
            current = current.parent
        }
        error("Could not locate project root from ${Paths.get("").toAbsolutePath()}")
    }

    private companion object {
        val REQUIRED_ASSETS = listOf(
            "app/src/main/assets/legal/privacy_policy.txt",
            "app/src/main/assets/legal/third_party_notices.txt",
            "app/src/main/assets/legal/model_attribution.txt",
            "app/src/main/assets/legal/onnxruntime_third_party_notices.txt",
        )

        val PRIVACY_DOCS = listOf(
            "app/src/main/assets/legal/privacy_policy.txt",
            "PRIVACY.md",
            "README.md",
            "README.zh-CN.md",
            "docs/architecture.md",
            "docs/google-play-listing.md",
        )

        val REQUIRED_DISCLOSURES: List<Pair<String, String>> = listOf(
            "app/src/main/assets/legal/privacy_policy.txt" to "Cloud LLM refinement (off by default)",
            "app/src/main/assets/legal/privacy_policy.txt" to "Microphone audio is never sent",
            "PRIVACY.md" to "Cloud LLM refinement (off by default)",
            "README.md" to "Cloud LLM refinement** (off by default)",
            "README.zh-CN.md" to "云端大模型润色**（默认关闭）",
            "docs/architecture.md" to "optional Cloud LLM refinement (off by default",
        )

        val FORBIDDEN_STALE_CLAIMS: List<String> = listOf(
            "No microphone audio, recognized text, or personal data is transmitted",
            "INTERNET` permission is used only for model downloads",
            "INTERNET` permission is used solely for",
            "INTERNET 权限仅用于",
            "no audio or transcripts are ever uploaded",
            "绝不上传音频或识别文本",
            "Recognized text is sent only to the currently active",
            "does not send audio or transcripts anywhere",
            "| Collect or share user data? | No |",
        )
    }
}
