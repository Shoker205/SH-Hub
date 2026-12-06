package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.core.architecture.ModuleId
import com.example.core.architecture.ModuleRegistry
import com.example.core.architecture.ModuleStatus
import com.example.ui.theme.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w360dp-h640dp")
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches ST Hub`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("ST Hub", appName)
    }

    @Test
    fun `architecture blueprint declares all 15 independent modules`() {
        val registry = ModuleRegistry()
        val ids = registry.descriptors.map { it.id }.toSet()
        assertEquals(ModuleId.entries.size, ids.size)
        assertEquals(15, ids.size)
        assertTrue(
            registry.descriptors.any {
                it.id == ModuleId.ANDROID_PLATFORM && it.status == ModuleStatus.PLATFORM_ACTIVE
            },
        )
    }

    @Test
    fun `navigation switches across all five sections and toggles theme live`() {
        composeRule.onNodeWithTag("screen_home").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_item_projects").performClick()
        composeRule.onNodeWithTag("screen_projects").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_item_terminal").performClick()
        composeRule.onNodeWithTag("screen_terminal").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_item_servers").performClick()
        composeRule.onNodeWithTag("screen_servers").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_item_settings").performClick()
        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()

        composeRule.onNodeWithTag("theme_mode_light").performClick()
        val app = ApplicationProvider.getApplicationContext<com.example.app.StHubApplication>()
        assertEquals(ThemeMode.LIGHT, app.container.themeController.themeMode.value)

        composeRule.onNodeWithTag("theme_mode_oled_black").performClick()
        assertEquals(ThemeMode.OLED_BLACK, app.container.themeController.themeMode.value)
    }
}
