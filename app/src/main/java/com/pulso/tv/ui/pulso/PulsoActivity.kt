package com.pulso.tv.ui.pulso

import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Bundle
import android.view.View
import androidx.activity.ComponentActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/** Phones and tablets get their own layout; TVs and TV boxes keep the original one. */
object PulsoForm {
    var touch = false
        private set

    fun detect(context: Context) {
        val pm = context.packageManager
        val uiMode = (context.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager).currentModeType
        touch = pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN) &&
            !pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) &&
            uiMode != Configuration.UI_MODE_TYPE_TELEVISION
    }
}

open class PulsoActivity : ComponentActivity() {

    /** True while the screen should hide the status and navigation bars. */
    protected open fun immersive(): Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        PulsoForm.detect(this)
        super.onCreate(savedInstanceState)
    }

    /** Space kept below the mini player, for screens with a bottom bar. */
    protected open val miniPlayerGap: Int get() = 12

    override fun onStart() {
        super.onStart()
        PulsoMini.onScreenStarted()
        PulsoLiveAlert.onScreenStarted(this)
    }

    override fun onResume() {
        super.onResume()
        if (this !is PulsoPlayerActivity) PulsoMini.show(this, miniPlayerGap)
        PulsoLiveAlert.attach(this)
    }

    override fun onPause() {
        PulsoLiveAlert.detach(this)
        PulsoMini.hide(this)
        super.onPause()
    }

    override fun onStop() {
        PulsoMini.onScreenStopped()
        PulsoLiveAlert.onScreenStopped()
        super.onStop()
    }

    override fun onPostCreate(savedInstanceState: Bundle?) {
        super.onPostCreate(savedInstanceState)
        if (!PulsoForm.touch) return
        // keep the content clear of the system bars, the camera notch and the keyboard
        ViewCompat.setOnApplyWindowInsetsListener(findViewById<View>(android.R.id.content)) { view, insets ->
            val i = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or
                    WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            view.setPadding(i.left, i.top, i.right, i.bottom)
            WindowInsetsCompat.CONSUMED
        }
        applyBars()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyBars()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyBars()
        // the screen turned: place and size the mini player again
        if (this !is PulsoPlayerActivity && lifecycle.currentState == androidx.lifecycle.Lifecycle.State.RESUMED) {
            PulsoMini.show(this, miniPlayerGap)
        }
    }

    protected fun applyBars() {
        if (!PulsoForm.touch) return
        WindowCompat.getInsetsController(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            if (immersive()) hide(WindowInsetsCompat.Type.systemBars())
            else show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
