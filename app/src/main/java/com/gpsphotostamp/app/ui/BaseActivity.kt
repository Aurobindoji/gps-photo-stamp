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
import com.gpsphotostamp.app.ShareProvider
import com.gpsphotostamp.app.data.AppLog
import com.gpsphotostamp.app.data.ProblemReport
import com.gpsphotostamp.app.data.Settings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import java.io.IOException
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

    /** Starts something outside this app. When the phone has nothing for it, says so and returns false. */
    fun open(intent: Intent, request: Int = NO_ANSWER): Boolean {
        try {
            startActivityForResult(intent, request)
            return true
        } catch (e: ActivityNotFoundException) {
            AppLog.w("App", "Cannot start ${intent.action}", e)
        } catch (e: SecurityException) {
            AppLog.w("App", "Cannot start ${intent.action}", e)
        }
        toast(R.string.no_app)
        return false
    }

    /** Makes the problem log and shows the ways to send it. False when that did not work. */
    suspend fun sendReport(): Boolean = try {
        val file = ProblemReport(this).file()
        open(Intent.createChooser(ShareProvider.reportIntent(this, file), null))
    } catch (e: IOException) {
        AppLog.w("App", "No report", e)
        toast(R.string.log_failed)
        false
    }

    private companion object {
        const val NO_ANSWER = -1
    }
}
