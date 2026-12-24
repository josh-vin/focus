package io.jvinnce.focus

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
import androidx.activity.addCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentManager
import io.jvinnce.focus.core.FocusState
import io.jvinnce.focus.core.Phase
import io.jvinnce.focus.data.Prefs
import io.jvinnce.focus.helper.isEinkDisplay
import io.jvinnce.focus.helper.isSystemAnimationsDisabled
import io.jvinnce.focus.helper.isTablet
import io.jvinnce.focus.ui.HomeFragment
import io.jvinnce.focus.ui.SetupFragment

class MainActivity : AppCompatActivity() {

    override fun attachBaseContext(context: Context) {
        val newConfig = Configuration(context.resources.configuration)
        newConfig.fontScale = Prefs(context).textSizeScale
        applyOverrideConfiguration(newConfig)
        super.attachBaseContext(context)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val prefs = Prefs(this)
        if (isEinkDisplay()) prefs.appTheme = AppCompatDelegate.MODE_NIGHT_NO
        AppCompatDelegate.setDefaultNightMode(prefs.appTheme)
        if (prefs.font.overlay != 0) theme.applyStyle(prefs.font.overlay, true)
        if (isEinkDisplay() || isSystemAnimationsDisabled()) theme.applyStyle(R.style.NoAnimationOverlay, true)
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        // Lowest priority: back never leaves the home screen. Screens above it are popped by their fragment manager.
        onBackPressedDispatcher.addCallback(this) { supportFragmentManager.popBackStack() }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction().replace(R.id.screen, HomeFragment()).commitNow()
            if (FocusState.get(this).phase == Phase.SETUP) open(SetupFragment())
        }
        // In Android 8.0, a translucent window cannot be locked to an orientation
        if (!isTablet(this) && Build.VERSION.SDK_INT != Build.VERSION_CODES.O)
            requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        window.addFlags(FLAG_LAYOUT_NO_LIMITS)
    }

    fun open(screen: Fragment) {
        supportFragmentManager.beginTransaction()
            .replace(R.id.screen, screen)
            .addToBackStack(null)
            .commit()
    }

    /** The home button. During setup it returns to the wizard, which sends the user out to Settings a lot. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (supportFragmentManager.findFragmentById(R.id.screen) is SetupFragment) return
        supportFragmentManager.popBackStack(null, FragmentManager.POP_BACK_STACK_INCLUSIVE)
    }
}
