package com.gpsphotostamp.app

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
import android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_ENABLED
import android.content.pm.PackageManager.DONT_KILL_APP
import com.gpsphotostamp.app.core.Festival
import com.gpsphotostamp.app.data.AppLog
import java.util.Calendar

/** Switches the launcher icon around festivals. All icons are inside the app, so this works offline. */
object FestivalIcon {

    /** Call only while the app is not on the screen: some launchers restart when an icon changes. */
    fun apply(context: Context) {
        val wanted = Festival.on(Calendar.getInstance())?.alias ?: Festival.DEFAULT_ALIAS
        val all = listOf(Festival.DEFAULT_ALIAS) + Festival.entries.map { it.alias }
        // The wanted icon comes first, so the app is never without one
        switch(context, wanted, true)
        all.filter { it != wanted }.forEach { switch(context, it, false) }
    }

    private fun switch(context: Context, alias: String, on: Boolean) {
        val component = ComponentName(context.packageName, "$NAMESPACE.$alias")
        val manager = context.packageManager
        val isOn = when (manager.getComponentEnabledSetting(component)) {
            COMPONENT_ENABLED_STATE_DEFAULT -> alias == Festival.DEFAULT_ALIAS     // as in the manifest
            COMPONENT_ENABLED_STATE_ENABLED -> true
            else -> false
        }
        if (isOn == on) return
        val state = if (on) COMPONENT_ENABLED_STATE_ENABLED else COMPONENT_ENABLED_STATE_DISABLED
        manager.setComponentEnabledSetting(component, state, DONT_KILL_APP)
        if (on) AppLog.i("Icon", "Now $alias")
    }

    /** One alarm for the next day the icon really changes. It does not wake the phone. */
    fun scheduleNext(context: Context) {
        val intent = PendingIntent.getBroadcast(
            context, REQUEST, Intent(context, FestivalReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        alarms.set(AlarmManager.RTC, Festival.nextChange(Calendar.getInstance()).timeInMillis, intent)
    }

    private const val NAMESPACE = "com.gpsphotostamp.app"     // of the manifest, also in debug builds
    private const val REQUEST = 7301                          // as in version 1, so that its daily alarm is replaced
}

/** After a restart, an update or a clock change, and on the day of the next change. */
@SuppressLint("UnsafeProtectedBroadcastReceiver")     // not exported: only Android and this app can reach it
class FestivalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        FestivalIcon.apply(context)
        FestivalIcon.scheduleNext(context)
    }
}
