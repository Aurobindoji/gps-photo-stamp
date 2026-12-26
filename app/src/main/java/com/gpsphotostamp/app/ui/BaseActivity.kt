package com.gpsphotostamp.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.view.View
import android.view.WindowInsets
import android.widget.Toast
import com.gpsphotostamp.app.R
import com.gpsphotostamp.app.data.Settings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import java.util.Locale

/** What every screen has in common: the chosen language, the screen edges and a scope that ends with it. */
abstract class BaseActivity : Activity() {
    val scope = MainScope()

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f          // "not set": the phone's own text size stays in force
                setLocale(Locale.forLanguageTag(if (Settings.isHindi(base)) "hi" else "en"))
            },
        )
    }

    override fun setContentView(view: View) {
        super.setContentView(view)
        // From Android 15 on, apps draw behind the system bars and the keyboard and have to make room themselves
        if (Build.VERSION.SDK_INT >= 35) {
            view.setOnApplyWindowInsetsListener { v, insets ->
                val edges = insets.getInsets(
                    WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime(),
                )
                v.setPadding(edges.left, edges.top, edges.right, edges.bottom)
                WindowInsets.CONSUMED
            }
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    fun toast(text: Int) = Toast.makeText(applicationContext, getString(text), Toast.LENGTH_LONG).show()

    /** Starts something outside this app and says so when the phone has nothing for it. */
    fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            toast(R.string.no_app)
        } catch (_: SecurityException) {
            toast(R.string.no_app)
        }
    }
}
