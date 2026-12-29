package io.github.sterramind.voxstroke

import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

data class PaddingValues(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
)

// WindowInsetsCompat works from API 28 up and avoids the framework systemWindowInset* getters deprecated in API 30.
private fun WindowInsetsCompat.barInsets(): Insets =
    getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())

fun View.applySystemBarPadding(base: PaddingValues = viewPadding()) {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.barInsets()
        view.setPadding(
            base.left + bars.left,
            base.top + bars.top,
            base.right + bars.right,
            base.bottom + bars.bottom,
        )
        insets
    }
    requestApplyInsets()
}

fun View.applyImePanelInsets() {
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.barInsets()
        view.setPadding(bars.left, 0, bars.right, bars.bottom)
        insets
    }
    requestApplyInsets()
}

fun View.viewPadding(): PaddingValues =
    PaddingValues(paddingLeft, paddingTop, paddingRight, paddingBottom)

// enableEdgeToEdge() is the AndroidX path that covers every API level, including the transparent bars.
// Its bar-colour setters live inside androidx.activity and are not app code.
// A screen with a bottom bar passes it as [bottomInsetTarget]: the bar then draws behind the
// navigation bar and keeps the inset as padding, so no blank strip sits under its surface.
fun ComponentActivity.configureEdgeToEdge(rootView: View, bottomInsetTarget: View? = null) {
    enableEdgeToEdge()
    window.configureDisplayCutout()
    if (bottomInsetTarget == null) {
        rootView.applySystemBarPadding(rootView.viewPadding())
        return
    }
    val rootBase = rootView.viewPadding()
    ViewCompat.setOnApplyWindowInsetsListener(rootView) { view, insets ->
        val bars = insets.barInsets()
        view.setPadding(
            rootBase.left + bars.left,
            rootBase.top + bars.top,
            rootBase.right + bars.right,
            rootBase.bottom,
        )
        insets
    }
    rootView.requestApplyInsets()
    val barBase = bottomInsetTarget.viewPadding()
    ViewCompat.setOnApplyWindowInsetsListener(bottomInsetTarget) { view, insets ->
        val bars = insets.barInsets()
        view.setPadding(barBase.left, barBase.top, barBase.right, barBase.bottom + bars.bottom)
        insets
    }
    bottomInsetTarget.requestApplyInsets()
}

// ALWAYS keeps content in the notch area in both orientations. SHORT_EDGES is deprecated in Android 15.
fun Window.configureDisplayCutout() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        attributes = attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }
}
