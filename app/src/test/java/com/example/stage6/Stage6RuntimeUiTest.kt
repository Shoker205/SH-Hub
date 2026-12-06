package com.example.stage6

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h840dp")
class Stage6RuntimeUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `settings opens runtime manager tabs filters and confirmation prompt`() {
        composeRule.onNodeWithTag("nav_item_settings").performClick()
        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()

        composeRule.onNodeWithTag("settings_item_runtime_manager").performScrollTo().performClick()
        composeRule.onNodeWithTag("screen_runtime_manager").assertIsDisplayed()

        // Built-in Web runtime appears in Installed list
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("ST Hub Web Static Engine").fetchSemanticsNodes().isNotEmpty()
        }

        // Switch to Store tab and filter by Python -> open install confirmation dialog
        composeRule.onNodeWithTag("runtime_tab_store").performClick()
        composeRule.onNodeWithTag("runtime_filter_python").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Python 3.12 (CPython Bionic)").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onAllNodesWithText("Установить").onFirst().performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Подтвердить установку").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("sthub_dialog_dismiss").performClick()

        // Switch to Policies tab and inspect toggles
        composeRule.onNodeWithTag("runtime_tab_policies").performClick()
        composeRule.onNodeWithTag("runtime_policy_mobile_switch").assertIsDisplayed()
        composeRule.onNodeWithTag("runtime_policy_wifi_auto_switch").assertIsDisplayed()

        // Back returns to Settings
        composeRule.onNodeWithTag("runtime_back_button").performClick()
        composeRule.onNodeWithTag("screen_settings").assertIsDisplayed()
    }

    @Test
    fun `web project workspace displays runtime card config sheet and web preview`() {
        composeRule.onNodeWithTag("nav_item_projects").performClick()
        composeRule.onNodeWithTag("projects_create_button").performClick()
        composeRule.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .onFirst()
            .performTextInput("WebStage6Ui")
        composeRule.onNodeWithTag("create_type_web").performClick()
        composeRule.onNodeWithTag("sthub_dialog_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("WebStage6Ui").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("WebStage6Ui").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("workspace_runtime_card").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("workspace_runtime_card").assertIsDisplayed()
        composeRule.onNodeWithTag("workspace_configure_runtime_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("project_runtime_save_config_button").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("project_runtime_save_config_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("project_runtime_save_config_button").fetchSemanticsNodes().isEmpty()
        }

        // Open built-in Web preview
        composeRule.onNodeWithTag("workspace_web_preview_button").performClick()
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithTag("screen_web_preview").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("screen_web_preview").assertIsDisplayed()
        composeRule.onNodeWithTag("web_preview_back_button").performClick()
        composeRule.onNodeWithTag("screen_project_workspace").assertIsDisplayed()
    }
}
