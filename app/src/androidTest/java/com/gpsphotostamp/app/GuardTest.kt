package com.gpsphotostamp.app

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gpsphotostamp.app.core.Festival
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileNotFoundException

/** What other apps and foreign files can reach. */
@RunWith(AndroidJUnit4::class)
class GuardTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = context.packageManager

    @Test
    fun onlyRealUpdatesAreInstalled() {
        val updater = context.app.updater
        assertFalse("the same version is no update", updater.isOurUpdate(File(context.applicationInfo.sourceDir)))
        val test = InstrumentationRegistry.getInstrumentation().context
        assertFalse("another app, even with the same signature", updater.isOurUpdate(File(test.applicationInfo.sourceDir)))
        val junk = File(context.cacheDir, "junk.apk").apply { writeText("not an app") }
        assertFalse("no app at all", updater.isOurUpdate(junk))
        junk.delete()
    }

    @Test
    fun onlyTheLauncherEntriesAreOpenToOthers() {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.GET_RECEIVERS or PackageManager.GET_PROVIDERS or
            PackageManager.GET_SERVICES or PackageManager.MATCH_DISABLED_COMPONENTS
        val info = manager.getPackageInfo(context.packageName, flags)
        val open = listOfNotNull(info.activities, info.receivers, info.services, info.providers).flatMap { it.toList() }
            .filter { it.exported && it.name.startsWith("com.gpsphotostamp") }.map { it.name.substringAfterLast('.') }
        assertEquals((listOf(Festival.DEFAULT_ALIAS) + Festival.entries.map { it.alias }).toSet(), open.toSet())
    }

    @Test
    fun theAppSharesItsApkAndNothingElse() {
        val resolver = context.contentResolver
        val address = ApkShareProvider.shareIntent(context).clipData!!.getItemAt(0).uri
        assertEquals(File(context.applicationInfo.sourceDir).length(), resolver.openInputStream(address)!!.use { it.readBytes() }.size.toLong())
        assertEquals("application/vnd.android.package-archive", resolver.getType(address))
        val base = "content://${context.packageName}.share"
        for (other in listOf("$base/", "$base/../shared_prefs/gps_stamp_settings.xml", "$base/%2e%2e%2fshared_prefs", "$address/x", "$address?x=1")) {
            try {
                resolver.openInputStream(Uri.parse(other))?.close()
                fail("$other was opened")
            } catch (_: FileNotFoundException) {
            }
        }
        try {
            resolver.openOutputStream(address)?.close()
            fail("the APK could be overwritten")
        } catch (_: FileNotFoundException) {
        }
    }

    @Test
    fun noPermissionForAllPhotos() {
        val wanted = manager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions!!.toSet()
        for (broad in listOf("READ_MEDIA_IMAGES", "READ_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "ACCESS_BACKGROUND_LOCATION")) {
            assertFalse(broad, "android.permission.$broad" in wanted)
        }
    }

    /** Run it with a photo of another app on the phone and the photo permission allowed. */
    @Test
    fun onlyOwnPhotosAreVisible() {
        if (android.os.Build.VERSION.SDK_INT < 29) return
        val owner = android.provider.MediaStore.Images.Media.OWNER_PACKAGE_NAME
        val images = android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        context.contentResolver.query(images, arrayOf(owner), null, null, null)!!.use { c ->
            while (c.moveToNext()) assertEquals(context.packageName, c.getString(0))
        }
    }

    @Test
    fun exactlyOneLauncherIconIsOn() {
        FestivalIcon.apply(context)
        val on = (listOf(Festival.DEFAULT_ALIAS) + Festival.entries.map { it.alias }).filter { alias ->
            val state = manager.getComponentEnabledSetting(ComponentName(context.packageName, "com.gpsphotostamp.app.$alias"))
            state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
                state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT && alias == Festival.DEFAULT_ALIAS
        }
        val today = Festival.on(java.util.Calendar.getInstance())?.alias ?: Festival.DEFAULT_ALIAS
        assertEquals(listOf(today), on)
        assertTrue(manager.getLaunchIntentForPackage(context.packageName) != null)
    }
}
