package com.coblax.examlock.ui.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.assertion.ViewAssertions.doesNotExist
import androidx.test.espresso.matcher.ViewMatchers.withContentDescription
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.coblax.examlock.LowRamProfileOverride
import com.coblax.examlock.MainActivity
import com.coblax.examlock.persistence.UserAgeGroup
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.readLowRamProfileOverride
import com.coblax.examlock.saveLowRamProfileOverride
import org.hamcrest.Matchers.anyOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NativeHomeSettingsUiTest {
    @get:Rule val composeRule = createEmptyComposeRule()

    @Test
    fun nativeSettingsCanResetTheRememberedAge() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val previousProfile = readLowRamProfileOverride(context)
        saveLowRamProfileOverride(context, LowRamProfileOverride.Ultra)
        UserAgeSession.select(context, UserAgeGroup.Under13, rememberOnDevice = true)
        try {
            ActivityScenario.launch(MainActivity::class.java).use {
                val changeAge = anyOf(
                    withText("Change user / age group"),
                    withText("Ganti pengguna / kelompok usia")
                )
                onView(changeAge).check(doesNotExist())
                onView(anyOf(withContentDescription("Settings"), withContentDescription("Pengaturan")))
                    .perform(click())
                onView(changeAge).perform(click())
                composeRule.onNode(hasText("User age group") or hasText("Kelompok usia pengguna"))
                    .assertIsDisplayed()
            }
        } finally {
            saveLowRamProfileOverride(context, previousProfile)
            UserAgeSession.reset(context)
        }
    }
}
