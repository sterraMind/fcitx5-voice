package io.github.sterramind.voxstroke

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/**
 * Standalone host for [ModelMarketFragment]: the download notification opens this
 * screen, while the settings screen shows the same fragment inline as its third tab.
 */
class ModelMarketActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        // Process-wide default: a fresh process starts in MODE_NIGHT_UNSPECIFIED, so every activity sets it.
        AppCompatDelegate.setDefaultNightMode(AppSettings(this).loadUiTheme().appCompatMode)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_model_market)
        configureEdgeToEdge(findViewById(R.id.market_host_root))
        findViewById<View>(R.id.market_back).setOnClickListener { finish() }
        if (supportFragmentManager.findFragmentById(R.id.market_fragment_container) == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.market_fragment_container, ModelMarketFragment())
                .commitNow()
        }
    }
}
