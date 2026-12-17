package app.tillroll.android

import android.content.pm.PackageManager
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Permissions the app's code needs at run time, checked on the merged manifest. */
@RunWith(RobolectricTestRunner::class)
class ManifestTest {
    @Test
    fun declaresUseBiometric() {
        // Without it, setting an app-lock password crashed the app on every launch (BiometricManager throws).
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains("android.permission.USE_BIOMETRIC"))
    }

    @Test
    fun declaresPostNotifications() {
        // Reminders (ADR 0130) come from the :reminders library manifest; without it Android 13+ drops them silently.
        val app = RuntimeEnvironment.getApplication()
        val info = app.packageManager.getPackageInfo(app.packageName, PackageManager.GET_PERMISSIONS)
        assertTrue(info.requestedPermissions.orEmpty().contains("android.permission.POST_NOTIFICATIONS"))
    }
}
