package org.fcitx.fcitx5.android.voice

import android.content.Context
import android.util.AttributeSet
import android.view.View.MeasureSpec
import android.widget.FrameLayout

/**
 * Root of the voice panel.
 *
 * The IME window adds the input view with wrap_content and ignores the layout_height of the
 * inflated root, so a plain FrameLayout collapses to its tallest child and the rows pile on top
 * of each other. This root forces the panel to its fixed height no matter how the window
 * measures it.
 */
class FixedHeightFrameLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    private val fixedHeight = resources.getDimensionPixelSize(R.dimen.voice_panel_height)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(fixedHeight, MeasureSpec.EXACTLY))
    }
}