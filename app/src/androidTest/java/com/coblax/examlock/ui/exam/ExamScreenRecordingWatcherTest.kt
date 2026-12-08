package com.coblax.examlock.ui.exam

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ExamScreenRecordingWatcherTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /**
     * Android 15+ accepts the callback (the manifest holds DETECT_SCREEN_RECORDING) and reports
     * "not recorded" right away; older Android has no API, so nothing is registered.
     */
    @Test
    fun registersOnAndroid15AndReportsNotRecorded() {
        val states = mutableListOf<Boolean>()
        composeRule.runOnUiThread {
            val unregister = ExamScreenRecordingWatcher.register(composeRule.activity) { states += it }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                assertNotNull(unregister)
                assertEquals(listOf(false), states)
                unregister!!.invoke()
            } else {
                assertNull(unregister)
                assertEquals(emptyList<Boolean>(), states)
            }
        }
    }
}
