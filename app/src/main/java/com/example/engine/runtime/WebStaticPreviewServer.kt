package com.example.engine.runtime

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.InputStreamReader
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.Locale

data class WebPreviewServerState(
    val isRunning: Boolean = false,
    val host: String = "127.0.0.1",
    val port: Int = 0,
    val rootPath: String = "",
    val baseUrl: String? = null,
    val error: String? = null,
)

/**
 * Built-in lightweight loopback HTTP/1.1 static file server (127.0.0.1) for Web projects.
 * Enforces canonical workspace path boundaries and serves HTML/CSS/JS/assets for preview
 * and future Hosting Engine integration.
 */
class WebStaticPreviewServer {

    private val _state = MutableStateFlow(WebPreviewServerState())
    val state: StateFlow<WebPreviewServerState> = _state.asStateFlow()

    private var serverSocket: ServerSocket? = null
    private var scope: CoroutineScope? = null
    private var acceptJob: Job? = null

    @Synchronized
    fun start(rootDirectory: File, preferredPort: Int = 0): Result<WebPreviewServerState> = runCatching {
        stop()
        val canonicalRoot = rootDirectory.canonicalFile
        require(canonicalRoot.exists() && canonicalRoot.isDirectory) {
            "Папка Web-проекта не найдена: ${rootDirectory.absolutePath}"
        }

        val socket = bindLoopbackSocket(preferredPort)
        val actualPort = socket.localPort
        val workerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        serverSocket = socket
        scope = workerScope
        acceptJob = workerScope.launch {
            while (isActive && !socket.isClosed) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                launch {
                    handleClient(client, canonicalRoot)
                }
            }
        }

        val running = WebPreviewServerState(
            isRunning = true,
            host = LOOPBACK_HOST,
            port = actualPort,
            rootPath = canonicalRoot.absolutePath,
            baseUrl = "http://$LOOPBACK_HOST:$actualPort/",
            error = null,
        )
        _state.value = running
        running
    }.onFailure { err ->
        _state.value = WebPreviewServerState(
            isRunning = false,
            error = err.message ?: "Не удалось запустить HTTP-сервер предпросмотра",
        )
    }

    @Synchronized
    fun stop() {
        runCatching { acceptJob?.cancel() }
        runCatching { serverSocket?.close() }
        runCatching { scope?.cancel() }
        acceptJob = null
        serverSocket = null
        scope = null
        _state.value = WebPreviewServerState(isRunning = false)
    }

    private fun bindLoopbackSocket(preferredPort: Int): ServerSocket {
        val loopback = InetAddress.getByName(LOOPBACK_HOST)
        if (preferredPort > 0) {
            runCatching { return ServerSocket(preferredPort, 32, loopback) }
        }
        return ServerSocket(0, 32, loopback)
    }

    private fun handleClient(client: Socket, rootCanonical: File) {
        client.use { socket ->
            socket.soTimeout = 5_000
            val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.UTF_8))
            val requestLine = reader.readLine() ?: return
            while (true) {
                val header = reader.readLine() ?: break
                if (header.isEmpty()) break
            }

            val parts = requestLine.split(' ')
            if (parts.size < 2) {
                sendSimpleResponse(socket, 400, "Bad Request", "Invalid HTTP request")
                return
            }
            val method = parts[0].uppercase(Locale.US)
            if (method != "GET" && method != "HEAD") {
                sendSimpleResponse(socket, 405, "Method Not Allowed", "Only GET/HEAD supported")
                return
            }

            val rawTarget = parts[1].substringBefore('?').substringBefore('#')
            val decoded = runCatching { URLDecoder.decode(rawTarget, "UTF-8") }.getOrDefault("/")
            val relPath = decoded.trimStart('/')

            val candidate = if (relPath.isEmpty()) {
                File(rootCanonical, "index.html")
            } else {
                val resolved = File(rootCanonical, relPath)
                if (resolved.isDirectory) File(resolved, "index.html") else resolved
            }.canonicalFile

            val rootPrefix = rootCanonical.path + File.separator
            if (candidate.path != rootCanonical.path && !candidate.path.startsWith(rootPrefix)) {
                sendSimpleResponse(socket, 403, "Forbidden", "Access denied")
                return
            }
            if (!candidate.exists() || !candidate.isFile) {
                sendSimpleResponse(socket, 404, "Not Found", "File not found: /$relPath")
                return
            }

            val mime = detectMimeType(candidate.name)
            val length = candidate.length()
            val out = socket.getOutputStream()
            val headers = buildString {
                append("HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(mime).append("\r\n")
                append("Content-Length: ").append(length).append("\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(headers.toByteArray(Charsets.US_ASCII))
            if (method == "GET") {
                BufferedInputStream(FileInputStream(candidate)).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            out.flush()
        }
    }

    private fun sendSimpleResponse(socket: Socket, code: Int, reason: String, bodyText: String) {
        val body = bodyText.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n")
            append("Content-Type: text/plain; charset=utf-8\r\n")
            append("Content-Length: ").append(body.size).append("\r\n")
            append("Connection: close\r\n\r\n")
        }
        val out = socket.getOutputStream()
        out.write(headers.toByteArray(Charsets.US_ASCII))
        out.write(body)
        out.flush()
    }

    companion object {
        const val LOOPBACK_HOST = "127.0.0.1"

        fun detectMimeType(fileName: String): String = when (fileName.substringAfterLast('.', "").lowercase(Locale.US)) {
            "html", "htm" -> "text/html; charset=utf-8"
            "css" -> "text/css; charset=utf-8"
            "js", "mjs" -> "application/javascript; charset=utf-8"
            "json" -> "application/json; charset=utf-8"
            "svg" -> "image/svg+xml"
            "png" -> "image/png"
            "jpg", "jpeg" -> "image/jpeg"
            "gif" -> "image/gif"
            "webp" -> "image/webp"
            "ico" -> "image/x-icon"
            "txt", "md" -> "text/plain; charset=utf-8"
            "wasm" -> "application/wasm"
            else -> "application/octet-stream"
        }
    }
}
