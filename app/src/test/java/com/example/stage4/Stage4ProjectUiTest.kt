package com.example.stage4

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h800dp")
class Stage4ProjectUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `create project open workspace and navigate back`() {
        composeRule.onNodeWithTag("nav_item_projects").performClick()
        composeRule.onNodeWithTag("screen_projects").assertIsDisplayed()

        composeRule.onNodeWithTag("projects_create_button").performClick()
        composeRule.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .onFirst()
            .performTextInput("DemoStage4")
        composeRule.onNodeWithTag("create_type_python").performClick()
        composeRule.onNodeWithTag("sthub_dialog_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("DemoStage4").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("DemoStage4").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("main.py").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("screen_project_workspace").assertIsDisplayed()
        composeRule.onNodeWithText("main.py").assertIsDisplayed()

        composeRule.onNodeWithTag("workspace_back_button").performClick()
        composeRule.onNodeWithTag("screen_projects").assertIsDisplayed()
    }
}
