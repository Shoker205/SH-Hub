package com.example.engine.editor

import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

data class EditorLanguageDescriptor(
    val id: String,
    val displayName: String,
    val textMateScope: String?,
    val extensions: Set<String>,
    val exactFileNames: Set<String> = emptySet(),
    val keywords: List<String> = emptyList(),
)

/**
 * Registry for built-in and dynamically registered editor languages.
 * Supports automatic detection by filename/extension as well as manual override.
 */
class LanguageRegistry {

    private val languages = CopyOnWriteArrayList<EditorLanguageDescriptor>()

    init {
        languages.addAll(DEFAULT_LANGUAGES)
    }

    fun allLanguages(): List<EditorLanguageDescriptor> = languages.toList()

    fun registerLanguage(descriptor: EditorLanguageDescriptor) {
        languages.removeAll { it.id.equals(descriptor.id, ignoreCase = true) }
        languages.add(descriptor)
    }

    fun findById(languageId: String?): EditorLanguageDescriptor {
        if (languageId.isNullOrBlank()) return PLAIN_TEXT
        return languages.firstOrNull { it.id.equals(languageId, ignoreCase = true) } ?: PLAIN_TEXT
    }

    fun detectForFile(fileName: String, manualOverrideId: String? = null): EditorLanguageDescriptor {
        if (!manualOverrideId.isNullOrBlank()) {
            return findById(manualOverrideId)
        }
        val cleanName = fileName.substringAfterLast('/').substringAfterLast('\\').trim()
        val lowerName = cleanName.lowercase(Locale.ROOT)
        languages.firstOrNull { desc ->
            desc.exactFileNames.any { it.equals(lowerName, ignoreCase = true) }
        }?.let { return it }

        val dotIndex = lowerName.lastIndexOf('.')
        val ext = if (dotIndex > 0 && dotIndex < lowerName.length - 1) {
            lowerName.substring(dotIndex + 1)
        } else {
            ""
        }
        if (ext.isNotEmpty()) {
            languages.firstOrNull { ext in it.extensions }?.let { return it }
        }
        return PLAIN_TEXT
    }

    companion object {
        const val PLAIN_TEXT_ID = "plaintext"

        val PLAIN_TEXT = EditorLanguageDescriptor(
            id = PLAIN_TEXT_ID,
            displayName = "Plain Text",
            textMateScope = null,
            extensions = setOf("txt", "log", "text", "cfg", "conf", "ini", "properties"),
            exactFileNames = setOf("readme", "license", ".gitignore"),
        )

        val DEFAULT_LANGUAGES: List<EditorLanguageDescriptor> = listOf(
            EditorLanguageDescriptor(
                id = "python",
                displayName = "Python",
                textMateScope = "source.python",
                extensions = setOf("py", "pyw", "pyi"),
                keywords = listOf(
                    "def", "class", "import", "from", "return", "async", "await", "if", "elif", "else",
                    "for", "while", "try", "except", "finally", "with", "as", "pass", "break", "continue",
                    "lambda", "yield", "match", "case", "True", "False", "None", "print", "len", "range",
                ),
            ),
            EditorLanguageDescriptor(
                id = "javascript",
                displayName = "JavaScript",
                textMateScope = "source.js",
                extensions = setOf("js", "mjs", "cjs", "jsx"),
                keywords = listOf(
                    "const", "let", "var", "function", "return", "async", "await", "import", "export",
                    "default", "from", "class", "extends", "if", "else", "switch", "case", "for", "while",
                    "try", "catch", "finally", "throw", "new", "this", "true", "false", "null", "undefined",
                    "console", "Promise",
                ),
            ),
            EditorLanguageDescriptor(
                id = "typescript",
                displayName = "TypeScript",
                textMateScope = "source.ts",
                extensions = setOf("ts", "tsx", "mts", "cts"),
                keywords = listOf(
                    "interface", "type", "enum", "implements", "readonly", "private", "protected", "public",
                    "const", "let", "function", "return", "async", "await", "import", "export", "class",
                    "string", "number", "boolean", "unknown", "never", "Record", "Partial", "Promise",
                ),
            ),
            EditorLanguageDescriptor(
                id = "html",
                displayName = "HTML",
                textMateScope = "text.html.basic",
                extensions = setOf("html", "htm", "xhtml"),
                keywords = listOf(
                    "<!DOCTYPE html>", "html", "head", "body", "meta", "title", "link", "script",
                    "style", "div", "span", "section", "header", "footer", "main", "button", "input",
                ),
            ),
            EditorLanguageDescriptor(
                id = "css",
                displayName = "CSS",
                textMateScope = "source.css",
                extensions = setOf("css", "scss"),
                keywords = listOf(
                    "display", "flex", "grid", "position", "margin", "padding", "color", "background",
                    "border", "border-radius", "font-family", "font-size", "width", "height", "@media",
                ),
            ),
            EditorLanguageDescriptor(
                id = "json",
                displayName = "JSON",
                textMateScope = "source.json",
                extensions = setOf("json", "jsonc"),
                exactFileNames = setOf("package.json", "tsconfig.json", "metadata.json"),
                keywords = listOf("true", "false", "null"),
            ),
            EditorLanguageDescriptor(
                id = "xml",
                displayName = "XML",
                textMateScope = "text.xml",
                extensions = setOf("xml", "xsd", "xsl", "svg", "plist"),
                exactFileNames = setOf("androidmanifest.xml"),
                keywords = listOf("xmlns:android", "manifest", "application", "resources", "string"),
            ),
            EditorLanguageDescriptor(
                id = "yaml",
                displayName = "YAML",
                textMateScope = "source.yaml",
                extensions = setOf("yaml", "yml"),
                keywords = listOf("true", "false", "null", "version", "services", "name", "steps"),
            ),
            EditorLanguageDescriptor(
                id = "shellscript",
                displayName = "Shell / Bash",
                textMateScope = "source.shell",
                extensions = setOf("sh", "bash", "zsh", "env"),
                exactFileNames = setOf(".bashrc", ".zshrc", ".profile", ".env", ".env.example"),
                keywords = listOf(
                    "if", "then", "else", "elif", "fi", "for", "do", "done", "while", "case", "esac",
                    "export", "local", "echo", "printf", "exit", "return", "source", "cd", "pwd",
                ),
            ),
            EditorLanguageDescriptor(
                id = "markdown",
                displayName = "Markdown",
                textMateScope = "text.html.markdown",
                extensions = setOf("md", "markdown", "mdx"),
                exactFileNames = setOf("readme.md", "changelog.md"),
                keywords = listOf("# ", "## ", "### ", "```", "- [ ] "),
            ),
            EditorLanguageDescriptor(
                id = "kotlin",
                displayName = "Kotlin",
                textMateScope = "source.kotlin",
                extensions = setOf("kt", "kts"),
                exactFileNames = setOf("build.gradle.kts", "settings.gradle.kts"),
                keywords = listOf(
                    "fun", "val", "var", "class", "data", "sealed", "interface", "object", "companion",
                    "override", "suspend", "return", "when", "if", "else", "for", "while", "import",
                    "package", "private", "internal", "public", "true", "false", "null", "Unit",
                ),
            ),
            EditorLanguageDescriptor(
                id = "java",
                displayName = "Java",
                textMateScope = "source.java",
                extensions = setOf("java"),
                keywords = listOf(
                    "public", "private", "protected", "class", "interface", "enum", "extends", "implements",
                    "static", "final", "void", "return", "if", "else", "for", "while", "switch", "case",
                    "try", "catch", "finally", "new", "import", "package", "true", "false", "null",
                ),
            ),
            EditorLanguageDescriptor(
                id = "sql",
                displayName = "SQL",
                textMateScope = "source.sql",
                extensions = setOf("sql", "ddl", "dml"),
                keywords = listOf(
                    "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
                    "CREATE", "TABLE", "ALTER", "DROP", "JOIN", "LEFT", "INNER", "ON", "GROUP", "BY",
                    "ORDER", "LIMIT", "PRIMARY", "KEY", "NOT", "NULL", "DEFAULT", "INDEX",
                ),
            ),
            PLAIN_TEXT,
        )
    }
}
