package io.github.sterramind.voxstroke

/**
 * 识别路径分流决策（openspec remote-asr-service，design.md 决策 1）。
 *
 * 纯函数、无 Android 依赖：输入法服务的模型装载与识别入口都以它的结果分流，
 * 「开关开启时不走本地模型初始化」由 JVM 单测直接覆盖。
 */
internal enum class VoiceAsrMode {
    /** 本地模式：加载模型、本地推理，与引入远程语音服务之前的行为一致。 */
    LOCAL_ENGINE,

    /** 远程模式：不加载任何本地 ASR 模型，录音停止后把音频发往云端接口。 */
    REMOTE_SERVICE;

    companion object {
        /**
         * 决策规则：
         * - 开关关闭 → [LOCAL_ENGINE]，与现状完全一致。
         * - 开关开启 → [REMOTE_SERVICE]，即使 base URL 非法也不做本地回退；
         *   「开关位置」是行为的唯一来源，地址错误在请求阶段以 invalid_url 提示。
         */
        fun decide(remoteAsrEnabled: Boolean): VoiceAsrMode =
            if (remoteAsrEnabled) REMOTE_SERVICE else LOCAL_ENGINE

        /**
         * 解析用户填写的 base URL；非法地址抛 [IllegalArgumentException]，
         * 由调用方映射为 `REMOTE_ASR_FAILED reason=invalid_url`。
         * 抽出来便于单测，同时避免每块音频都重新构造 URL。
         */
        fun endpointOf(baseUrl: String): java.net.URL =
            try {
                RemoteAsrClient.buildTranscriptionEndpoint(baseUrl)
            } catch (error: RemoteAsrException) {
                throw IllegalArgumentException(error.message, error)
            }

        /** 是否为可用的（协议正确且能解析的）base URL；设置页与日志分流使用。 */
        fun isValidBaseUrl(baseUrl: String): Boolean = try {
            RemoteAsrClient.buildTranscriptionEndpoint(baseUrl)
            true
        } catch (error: RemoteAsrException) {
            false
        }
    }
}
