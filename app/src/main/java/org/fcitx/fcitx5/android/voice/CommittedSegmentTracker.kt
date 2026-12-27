package org.fcitx.fcitx5.android.voice

/**
 * 已提交片段跟踪器（committed-segment tracker）：记住「上一句已上屏文本」，供「修正上一句」功能使用。
 *
 * 设计约束（对齐 OpenSpec change `post-commit-correction`）：
 *  - 每次 `commitText` 后调用 [record]，记录该句文本；
 *  - 「修正」入口按下时，服务层用 `InputConnection.setComposingText(lastSegment, 1, lastSegmentLength)`
 *    把上一句变成可编辑 composing，用户改完 `finishComposing()` 落字；
 *  - 输入会话重置 / 失焦 / 取消时调用 [reset]，避免把旧会话的片段套到新的输入框；
 *  - 纯 JVM 可实现、可单测（不依赖 Android InputConnection）。
 */
internal class CommittedSegmentTracker {

    @Volatile
    private var lastSegment: String? = null

    /** 记录一次已提交的片段。空串视为无片段。 */
    fun record(text: String) {
        lastSegment = text.ifEmpty { null }
    }

    /** 上一句已上屏文本；无则为 null。 */
    fun lastSegment(): String? = lastSegment

    /** 上一句长度，供 `setComposingText` 的 replacement 参数使用。 */
    fun lastSegmentLength(): Int = lastSegment?.length ?: 0

    /** 是否存在可修正的上一句。 */
    fun hasSegment(): Boolean = !lastSegment.isNullOrEmpty()

    /** 会话重置 / 失焦 / 取消时清空。 */
    fun reset() {
        lastSegment = null
    }
}
