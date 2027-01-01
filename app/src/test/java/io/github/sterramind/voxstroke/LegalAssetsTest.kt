package io.github.sterramind.voxstroke

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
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
    fun privacyDocumentsMentionCloudRefinement() {
        val root = projectRoot()
        val contents = PRIVACY_DOCS.associateWith { relativePath ->
            String(Files.readAllBytes(root.resolve(relativePath)), Charsets.UTF_8).lowercase()
        }
        contents.forEach { (relativePath, content) ->
            assertTrue(
                "$relativePath must say that Cloud LLM refinement sends recognized text to the configured endpoint",
                content.contains("cloud llm refinement") || content.contains("云端大模型润色"),
            )
        }
        STALE_CLAIMS.forEach { claim ->
            contents.forEach { (relativePath, content) ->
                assertTrue(
                    "$relativePath still says: $claim",
                    !content.contains(claim),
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
        val PRIVACY_DOCS = listOf(
            "app/src/main/assets/legal/privacy_policy.txt",
            "PRIVACY.md",
            "README.md",
            "README.zh-CN.md",
            "docs/architecture.md",
            "docs/google-play-listing.md",
        )
        val STALE_CLAIMS = listOf(
            "audio and transcripts are never uploaded",
            "is used solely for user-initiated model market downloads",
            "transcripts are committed only to the active android",
            "绝不上传音频或识别文本",
            "识别文本只提交给当前 android",
            "the app does not upload or download model packages",
            "the app itself does not send audio or transcripts anywhere",
            "no microphone audio, recognized text, or personal data is transmitted over the network",
            "the app never initiates an outbound connection with audio or transcript data",
            "绝不上传音频或文本",
        )
        val REQUIRED_ASSETS = listOf(
            "app/src/main/assets/legal/privacy_policy.txt",
            "app/src/main/assets/legal/third_party_notices.txt",
            "app/src/main/assets/legal/model_attribution.txt",
            "app/src/main/assets/legal/onnxruntime_third_party_notices.txt",
        )
    }
}
