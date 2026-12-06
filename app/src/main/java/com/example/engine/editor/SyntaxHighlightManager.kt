package com.example.engine.editor

import android.content.Context
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.Language
import io.github.rosemoe.sora.langs.textmate.TextMateColorScheme
import io.github.rosemoe.sora.langs.textmate.TextMateLanguage
import io.github.rosemoe.sora.langs.textmate.registry.FileProviderRegistry
import io.github.rosemoe.sora.langs.textmate.registry.GrammarRegistry
import io.github.rosemoe.sora.langs.textmate.registry.ThemeRegistry
import io.github.rosemoe.sora.langs.textmate.registry.model.ThemeModel
import io.github.rosemoe.sora.langs.textmate.registry.provider.AssetsFileResolver
import io.github.rosemoe.sora.widget.CodeEditor
import org.eclipse.tm4e.core.registry.IThemeSource
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates Sora Editor TextMate grammars, language configurations, and SlantTech dark/light themes.
 */
class SyntaxHighlightManager(
    context: Context,
) {
    private val appContext = context.applicationContext
    private val initialized = AtomicBoolean(false)
    private val grammarsLoaded = AtomicBoolean(false)

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (initialized.get()) return grammarsLoaded.get()

        val loadedOk = runCatching {
            FileProviderRegistry.getInstance().addFileProvider(AssetsFileResolver(appContext.assets))

            val themeRegistry = ThemeRegistry.getInstance()
            loadThemeAssetIfMissing(
                themeRegistry = themeRegistry,
                assetPath = OLED_DARK_THEME_ASSET,
                themeName = OLED_DARK_THEME_NAME,
                isDark = true,
            )
            loadThemeAssetIfMissing(
                themeRegistry = themeRegistry,
                assetPath = LIGHT_THEME_ASSET,
                themeName = LIGHT_THEME_NAME,
                isDark = false,
            )
            themeRegistry.setTheme(OLED_DARK_THEME_NAME)

            GrammarRegistry.getInstance().loadGrammars(LANGUAGES_INDEX_ASSET)
        }.isSuccess

        grammarsLoaded.set(loadedOk)
        initialized.set(true)
        return loadedOk
    }

    fun applyTheme(editor: CodeEditor, isDarkTheme: Boolean) {
        val tmReady = ensureInitialized()
        if (!tmReady) return

        val themeName = if (isDarkTheme) OLED_DARK_THEME_NAME else LIGHT_THEME_NAME
        runCatching {
            val themeRegistry = ThemeRegistry.getInstance()
            themeRegistry.setTheme(themeName)
            if (editor.colorScheme !is TextMateColorScheme) {
                editor.colorScheme = TextMateColorScheme.create(themeRegistry)
            } else {
                themeRegistry.currentThemeModel?.let { model ->
                    (editor.colorScheme as TextMateColorScheme).setTheme(model)
                }
            }
        }
    }

    fun createLanguage(
        descriptor: EditorLanguageDescriptor,
        autoCompleteEnabled: Boolean,
        tabSize: Int,
    ): Language {
        val tmReady = ensureInitialized()
        val scope = descriptor.textMateScope
        if (!tmReady || scope.isNullOrBlank()) {
            return EmptyLanguage()
        }

        return runCatching {
            val tmLang = TextMateLanguage.create(scope, autoCompleteEnabled)
            tmLang.tabSize = tabSize
            tmLang.useTab(false)
            tmLang.isAutoCompleteEnabled = autoCompleteEnabled
            if (descriptor.keywords.isNotEmpty()) {
                tmLang.setCompleterKeywords(descriptor.keywords.toTypedArray())
            }
            tmLang
        }.getOrElse {
            EmptyLanguage()
        }
    }

    fun applyLanguage(
        editor: CodeEditor,
        descriptor: EditorLanguageDescriptor,
        settings: EditorSettings,
    ) {
        val language = createLanguage(
            descriptor = descriptor,
            autoCompleteEnabled = settings.autoCompleteEnabled,
            tabSize = settings.tabSize,
        )
        editor.setEditorLanguage(language)
    }

    private fun loadThemeAssetIfMissing(
        themeRegistry: ThemeRegistry,
        assetPath: String,
        themeName: String,
        isDark: Boolean,
    ) {
        if (themeRegistry.findThemeByThemeName(themeName) != null) return
        appContext.assets.open(assetPath).use { stream ->
            val model = ThemeModel(
                IThemeSource.fromInputStream(stream, assetPath.substringAfterLast('/'), null),
                themeName,
            ).apply {
                this.isDark = isDark
            }
            themeRegistry.loadTheme(model)
        }
    }

    companion object {
        const val LANGUAGES_INDEX_ASSET = "textmate/languages.json"
        const val OLED_DARK_THEME_ASSET = "textmate/sthub_oled_dark.json"
        const val LIGHT_THEME_ASSET = "textmate/sthub_light.json"
        const val OLED_DARK_THEME_NAME = "sthub_oled_dark"
        const val LIGHT_THEME_NAME = "sthub_light"
    }
}
