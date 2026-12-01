package com.coblax.examlock.runtime

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BluetoothStatusReadTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun systemStatusIsReadableWithoutBluetoothPermissions() {
        assertFalse(requiresBluetoothExamPermission())
        assertNotNull(readBluetoothEnabledSetting(context))
    }

    @Test
    @SdkSuppress(minSdkVersion = 29)
    fun settingChangesUpdateTheExamGuardWithoutNearbyDeviceAccess() {
        assumeTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH))
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        val resolver = context.contentResolver
        val original = Settings.Global.getString(resolver, Settings.Global.BLUETOOTH_ON)
        automation.adoptShellPermissionIdentity(Manifest.permission.WRITE_SECURE_SETTINGS)
        try {
            assertTrue(Settings.Global.putInt(resolver, Settings.Global.BLUETOOTH_ON, 1))
            assertTrue(isBluetoothEnabledForExam(context))
            assertTrue(Settings.Global.putInt(resolver, Settings.Global.BLUETOOTH_ON, 0))
            assertFalse(isBluetoothEnabledForExam(context))
        } finally {
            Settings.Global.putString(resolver, Settings.Global.BLUETOOTH_ON, original)
            automation.dropShellPermissionIdentity()
        }
    }
}
