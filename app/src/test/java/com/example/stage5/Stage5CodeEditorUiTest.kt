package com.example.stage5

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
class Stage5CodeEditorUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `open project file inside sora code editor and navigate back`() {
        composeRule.onNodeWithTag("nav_item_projects").performClick()
        composeRule.onNodeWithTag("projects_create_button").performClick()
        composeRule.onAllNodes(hasSetTextAction() and hasAnyAncestor(isDialog()))
            .onFirst()
            .performTextInput("EditorUiDemo")
        composeRule.onNodeWithTag("create_type_python").performClick()
        composeRule.onNodeWithTag("sthub_dialog_confirm").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("EditorUiDemo").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("EditorUiDemo").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("main.py").fetchSemanticsNodes().isNotEmpty()
        }
        // Clicking a file in workspace opens it directly in the Sora Code Editor
        composeRule.onNodeWithText("main.py").performClick()

        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("python · Ln 1, Col 1 · UTF-8").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("screen_code_editor").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_tab_strip").assertIsDisplayed()
        composeRule.onNodeWithTag("sora_code_editor_view").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_symbol_bar").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_save_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_item_home").assertDoesNotExist()

        composeRule.onNodeWithTag("editor_back_button").performClick()
        composeRule.onNodeWithTag("screen_project_workspace").assertIsDisplayed()
    }
}
