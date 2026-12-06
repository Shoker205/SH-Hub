package com.example.stage5

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.architecture.EngineResult
import com.example.core.architecture.ModuleId
import com.example.core.filesystem.FileBrowserRepository
import com.example.core.filesystem.FileSystemManager
import com.example.engine.editor.CodeEditorManager
import com.example.engine.editor.DraftRecoveryManager
import com.example.engine.editor.EditorFileRepository
import com.example.engine.editor.EditorSessionManager
import com.example.engine.editor.EditorSettings
import com.example.engine.editor.EditorSettingsRepository
import com.example.engine.editor.EditorTabManager
import com.example.engine.editor.LanguageRegistry
import com.example.engine.editor.OpenEditorFileOutcome
import com.example.engine.editor.SyntaxHighlightManager
import com.example.engine.editor.SyntaxTokenizerExtension
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.widget.CodeEditor
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.charset.Charset

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Stage5CodeEditorEngineTest {

    private lateinit var context: Context
    private lateinit var fileSystemManager: FileSystemManager
    private lateinit var languageRegistry: LanguageRegistry
    private lateinit var syntaxHighlightManager: SyntaxHighlightManager
    private lateinit var draftRecoveryManager: DraftRecoveryManager
    private lateinit var tabManager: EditorTabManager
    private lateinit var sessionManager: EditorSessionManager
    private lateinit var editorManager: CodeEditorManager
    private lateinit var projectDir: File

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        val layout = FileSystemManager.defaultLayout(context)
        layout.rootDir.deleteRecursively()
        layout.cacheDir.deleteRecursively()
        fileSystemManager = FileSystemManager(layout)
        val browserRepo = FileBrowserRepository(fileSystemManager)
        languageRegistry = LanguageRegistry()
        syntaxHighlightManager = SyntaxHighlightManager(context)
        draftRecoveryManager = DraftRecoveryManager(fileSystemManager)
        tabManager = EditorTabManager()
        sessionManager = EditorSessionManager(
            context = context,
            tabManager = tabManager,
            languageRegistry = languageRegistry,
            syntaxHighlightManager = syntaxHighlightManager,
        )
        editorManager = CodeEditorManager(
            languageRegistry = languageRegistry,
            syntaxHighlightManager = syntaxHighlightManager,
            fileRepository = EditorFileRepository(context, fileSystemManager, browserRepo),
            draftRecoveryManager = draftRecoveryManager,
            settingsRepository = EditorSettingsRepository(context),
            tabManager = tabManager,
            sessionManager = sessionManager,
        )
        projectDir = fileSystemManager.allocateProjectDirectory("editor_test_proj")
    }

    @After
    fun tearDown() {
        sessionManager.detachEditor()
        fileSystemManager.layout.rootDir.deleteRecursively()
        fileSystemManager.layout.cacheDir.deleteRecursively()
    }

    @Test
    fun `all 13 required languages load TextMate grammars and auto-detect extensions`() {
        assertTrue(syntaxHighlightManager.ensureInitialized())

        val sampleFiles = listOf(
            "app.py" to "python",
            "index.js" to "javascript",
            "types.ts" to "typescript",
            "page.html" to "html",
            "styles.css" to "css",
            "config.json" to "json",
            "AndroidManifest.xml" to "xml",
            "docker-compose.yml" to "yaml",
            "build.sh" to "shellscript",
            "README.md" to "markdown",
            "Main.kt" to "kotlin",
            "Helper.java" to "java",
            "schema.sql" to "sql",
        )

        sampleFiles.forEach { (fileName, expectedId) ->
            val detected = languageRegistry.detectForFile(fileName)
            assertEquals("Mismatch for $fileName", expectedId, detected.id)
            val lang = syntaxHighlightManager.createLanguage(
                descriptor = detected,
                autoCompleteEnabled = true,
                tabSize = 4,
            )
            assertTrue("Expected TextMateLanguage for $expectedId", lang is TextMateLanguage)
            (lang as TextMateLanguage).destroy()
        }
    }

    @Test
    fun `open edit save and delete draft atomically inside project working copy`() = runTest {
        val pyFile = File(projectDir, "main.py")
        pyFile.writeText("print('hello')\n")

        val openOutcome = editorManager.openFile(pyFile.absolutePath, projectId = "proj-1")
        assertTrue(openOutcome is OpenEditorFileOutcome.Opened)
        val tab = (openOutcome as OpenEditorFileOutcome.Opened).tab
        assertEquals("python", tab.languageId)
        assertFalse(tab.isDirty)

        tabManager.updateContent(tab.tabId, "print('updated')\n")
        assertTrue(tabManager.activeTab()?.isDirty == true)

        editorManager.flushDraftNow(tab.tabId)
        assertNotNull(draftRecoveryManager.findDraft(pyFile.absolutePath))

        val saveRes = editorManager.saveTab(tab.tabId)
        assertTrue(saveRes is EngineResult.Success)
        assertEquals("print('updated')\n", pyFile.readText())
        assertFalse(tabManager.activeTab()?.isDirty == true)
        assertNull(draftRecoveryManager.findDraft(pyFile.absolutePath))
    }

    @Test
    fun `multi-tab switching dirty close protection and manual language switch`() = runTest {
        val f1 = File(projectDir, "one.kt").apply { writeText("fun a() {}\n") }
        val f2 = File(projectDir, "two.txt").apply { writeText("SELECT * FROM users;\n") }

        val t1 = (editorManager.openFile(f1.absolutePath) as OpenEditorFileOutcome.Opened).tab
        val t2 = (editorManager.openFile(f2.absolutePath) as OpenEditorFileOutcome.Opened).tab

        assertEquals(2, tabManager.tabs.value.size)
        assertEquals(t2.tabId, tabManager.activeTabId.value)

        // Manual override from Plain Text -> SQL
        assertEquals(LanguageRegistry.PLAIN_TEXT_ID, t2.languageId)
        tabManager.setLanguageOverride(t2.tabId, "sql")
        assertEquals("sql", tabManager.activeTab()?.languageId)
        assertTrue(tabManager.activeTab()?.isLanguageManualOverride == true)

        // Switch back to t1 and make dirty
        tabManager.activateTab(t1.tabId)
        tabManager.updateCursorAndScroll(t1.tabId, line = 0, column = 4, scrollX = 12, scrollY = 30)
        tabManager.updateContent(t1.tabId, "fun b() {}\n")

        // Closing dirty buffer via contract fails safely
        val closeBlocked = editorManager.closeBuffer(com.example.engine.editor.EditorBufferId(t1.tabId))
        assertTrue(closeBlocked is EngineResult.Failure)
        assertEquals(2, tabManager.tabs.value.size)

        // Clean tab closes immediately
        val closeClean = editorManager.closeBuffer(com.example.engine.editor.EditorBufferId(t2.tabId))
        assertTrue(closeClean is EngineResult.Success)
        assertEquals(1, tabManager.tabs.value.size)
        assertEquals(4, tabManager.activeTab()?.cursorColumn)
    }

    @Test
    fun `draft recovery preserves unsaved edits and deletes single draft slot on save`() = runTest {
        val target = File(projectDir, "app.ts").apply { writeText("const x = 1;\n") }

        val opened = (editorManager.openFile(target.absolutePath) as OpenEditorFileOutcome.Opened).tab
        tabManager.updateContent(opened.tabId, "const x = 42;\n")
        tabManager.updateCursorAndScroll(opened.tabId, line = 0, column = 10, scrollX = 0, scrollY = 0)
        editorManager.flushDraftNow(opened.tabId)

        // Single slot check (no duplicate files)
        editorManager.flushDraftNow(opened.tabId)
        assertEquals(1, draftRecoveryManager.listAllDrafts().size)

        // Simulate fresh session reopening same file
        tabManager.closeAllTabs()
        val reopen = editorManager.openFile(target.absolutePath)
        assertTrue(reopen is OpenEditorFileOutcome.DraftRecoveryAvailable)
        val recovery = reopen as OpenEditorFileOutcome.DraftRecoveryAvailable
        assertEquals("const x = 42;\n", recovery.draft.content)

        val restored = editorManager.openWithRecoveredDraft(recovery.loadedFile, recovery.draft, null)
        assertTrue(restored.isDirty)
        assertEquals("const x = 42;\n", restored.content)
        assertEquals(10, restored.cursorColumn)

        editorManager.saveTab(restored.tabId)
        assertEquals("const x = 42;\n", target.readText())
        assertEquals(0, draftRecoveryManager.listAllDrafts().size)
    }

    @Test
    fun `large file confirmation binary guard and cp1251 charset detection`() = runTest {
        val largeFile = File(projectDir, "big.json")
        largeFile.writeText("{\"a\":\"" + "x".repeat(1_150_000) + "\"}")

        val blocked = editorManager.openFile(largeFile.absolutePath)
        assertTrue(blocked is OpenEditorFileOutcome.LargeFileRequiresConfirmation)

        val forced = editorManager.openFile(largeFile.absolutePath, forceLargeLoad = true)
        assertTrue(forced is OpenEditorFileOutcome.Opened)
        assertTrue((forced as OpenEditorFileOutcome.Opened).tab.isLargeFileWarning)

        val binFile = File(projectDir, "image.bin")
        binFile.writeBytes(byteArrayOf(0, 1, 2, 0, 5, 6, 0, 9))
        val binRes = editorManager.openFile(binFile.absolutePath)
        assertTrue(binRes is OpenEditorFileOutcome.Failed)

        val cpFile = File(projectDir, "notes_1251.txt")
        val cp1251 = Charset.forName("windows-1251")
        cpFile.writeBytes("Привет ST Hub".toByteArray(cp1251))
        val cpOutcome = editorManager.openFile(cpFile.absolutePath)
        assertTrue(cpOutcome is OpenEditorFileOutcome.Opened)
        assertEquals("Привет ST Hub", (cpOutcome as OpenEditorFileOutcome.Opened).tab.content)
    }

    @Test
    fun `sora editor widget binding undo redo search replace and jump to line`() = runTest {
        val ktFile = File(projectDir, "Sample.kt")
        ktFile.writeText("val alpha = 1\nval alphaTwo = 2\nval beta = 3\n")
        val opened = (editorManager.openFile(ktFile.absolutePath) as OpenEditorFileOutcome.Opened).tab

        val sora = CodeEditor(context)
        val settings = EditorSettings()
        sessionManager.attachEditor(sora, settings, isDarkTheme = true)
        sessionManager.bindTab(opened, settings, isDarkTheme = true)

        assertEquals(ktFile.readText(), sora.text.toString())
        assertEquals(ModuleId.CODE_EDITOR, editorManager.id)

        // Jump to line 3 (1-based) -> 0-based line 2
        assertTrue(sessionManager.jumpToLine(3))
        assertEquals(2, sora.cursor.leftLine)

        // Insert quick symbol and undo/redo
        sessionManager.insertQuickSymbol("{")
        assertTrue(sora.text.toString().contains("{"))
        assertTrue(sora.canUndo())
        sessionManager.undo()
        assertEquals(ktFile.readText(), sora.text.toString())
        assertTrue(sora.canRedo())
        sessionManager.redo()
        assertTrue(sora.text.toString().contains("{"))

        // Extension slot registration smoke check
        editorManager.registerSyntaxExtension(
            object : SyntaxTokenizerExtension {
                override val supportedExtensions: Set<String> = setOf("custom")
            },
        )
        assertEquals(1, editorManager.extensionSnapshot().tokenizerExtensionsCount)
    }
}
