package io.github.sterramind.voxstroke

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 远程语音服务开关的分流决策单测（openspec remote-asr-service）：
 * 开启远程语音服务时输入法服务必须完全跳过本地 ASR 模型初始化与预热。
 */
class VoiceAsrModeTest {
    @Test
    fun disabledSwitchKeepsLocalEnginePath() {
        assertEquals(VoiceAsrMode.LOCAL_ENGINE, VoiceAsrMode.decide(remoteAsrEnabled = false))
    }

    @Test
    fun enabledSwitchForcesRemoteServicePath() {
        assertEquals(VoiceAsrMode.REMOTE_SERVICE, VoiceAsrMode.decide(remoteAsrEnabled = true))
    }

    @Test
    fun enabledDecisionIsIndependentOfEndpointValidity() {
        // 地址非法只影响发起请求，不影响「不加载本地模型」的分流决策。
        assertEquals(VoiceAsrMode.REMOTE_SERVICE, VoiceAsrMode.decide(remoteAsrEnabled = true))
        assertFalse(VoiceAsrMode.isValidBaseUrl(""))
        assertFalse(VoiceAsrMode.isValidBaseUrl("100.64.0.8:8765"))
        assertFalse(VoiceAsrMode.isValidBaseUrl("ftp://100.64.0.8:8765"))
    }

    @Test
    fun validBaseUrlsIncludeHttpAndHttps() {
        assertTrue(VoiceAsrMode.isValidBaseUrl("http://100.64.0.8:8765"))
        assertTrue(VoiceAsrMode.isValidBaseUrl("https://asr.example.com"))
        assertTrue(VoiceAsrMode.isValidBaseUrl("  http://100.64.0.8:8765  "))
    }

    @Test
    fun endpointOfAppendsTranscriptionsPath() {
        val endpoint = VoiceAsrMode.endpointOf("http://100.64.0.8:8765/")

        assertEquals("http://100.64.0.8:8765/v1/audio/transcriptions", endpoint.toString())
    }

    @Test
    fun endpointOfKeepsExplicitTranscriptionsPath() {
        val endpoint = VoiceAsrMode.endpointOf("http://100.64.0.8:8765/v1/audio/transcriptions")

        assertEquals("http://100.64.0.8:8765/v1/audio/transcriptions", endpoint.toString())
    }

    @Test
    fun endpointOfRejectsInvalidAddress() {
        try {
            VoiceAsrMode.endpointOf("not a url")
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.isNotEmpty())
        }
    }
}
