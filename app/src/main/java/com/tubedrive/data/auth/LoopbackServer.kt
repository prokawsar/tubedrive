package com.tubedrive.data.auth

import android.net.Uri
import android.util.Log
import com.tubedrive.data.AuthFlowException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Collections

/**
 * Minimal one-shot HTTP server on 127.0.0.1 that receives Google's OAuth redirect
 * (the "Desktop app" loopback flow). Only binds to loopback, so nothing off-device can reach it.
 */
class LoopbackServer private constructor(private val socket: ServerSocket) : Closeable {

    val port: Int get() = socket.localPort
    val redirectUri: String get() = "http://127.0.0.1:$port"

    /**
     * Waits for the redirect and returns its query parameters. Cancellable (polls every second).
     * Each connection is handled on its own, so an idle pre-connect from the browser can't hold up the real request.
     */
    suspend fun awaitRedirect(timeoutMs: Long): Map<String, String> = withContext(Dispatchers.IO) {
        Log.i(TAG, "Waiting for Google's redirect on $redirectUri")
        socket.soTimeout = 1000
        val deadline = System.currentTimeMillis() + timeoutMs
        val result = CompletableDeferred<Map<String, String>>()
        val open = Collections.synchronizedSet(mutableSetOf<Socket>())
        try {
            while (!result.isCompleted) {
                ensureActive()
                if (System.currentTimeMillis() > deadline) {
                    throw AuthFlowException("Sign-in timed out. Please try again.")
                }
                val client = try {
                    socket.accept()
                } catch (_: SocketTimeoutException) {
                    continue
                }
                open += client
                launch {
                    try {
                        handle(client)?.let { result.complete(it) }
                    } finally {
                        open -= client
                    }
                }
            }
            Log.i(TAG, "Redirect received")
            result.await()
        } finally {
            // Unblock handlers still waiting on idle connections, so this returns straight away.
            synchronized(open) { open.toList() }.forEach { runCatching { it.close() } }
        }
    }

    /** Reads one request. Returns its parameters if it is the OAuth redirect, otherwise null (e.g. /favicon.ico). */
    private fun handle(c: Socket): Map<String, String>? = c.use {
        c.soTimeout = 10_000
        val requestLine = runCatching { c.getInputStream().bufferedReader().readLine() }.getOrNull()
        val path = requestLine?.split(" ")?.getOrNull(1)
        val params = path?.let { parseRedirect("http://127.0.0.1$it") }
        Log.i(TAG, "Request ${path?.substringBefore('?') ?: "(none)"} → ${params?.keys ?: "not the redirect"}")
        if (params == null) {
            respond(c, 404, "Not found")
            null
        } else {
            respond(c, 200, if (params.containsKey("code")) SUCCESS_HTML else ERROR_HTML)
            params
        }
    }

    private fun respond(c: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val status = if (code == 200) "200 OK" else "404 Not Found"
        val header = "HTTP/1.1 $status\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        runCatching {
            c.getOutputStream().apply {
                write(header.toByteArray(Charsets.US_ASCII))
                write(bytes)
                flush()
            }
        }
    }

    override fun close() {
        runCatching { socket.close() }
    }

    companion object {
        private const val TAG = "TubeDriveAuth"

        fun start(): LoopbackServer =
            LoopbackServer(ServerSocket(0, 16, InetAddress.getByName("127.0.0.1")))

        /**
         * Parses an OAuth redirect URL (from the loopback request, or pasted from the browser's address bar).
         * Returns its query parameters, or null if it carries neither `code` nor `error`.
         */
        fun parseRedirect(url: String): Map<String, String>? {
            val text = url.trim().let { if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it" }
            val uri = runCatching { Uri.parse(text) }.getOrNull() ?: return null
            val params = runCatching {
                uri.queryParameterNames.associateWith { uri.getQueryParameter(it).orEmpty() }
            }.getOrNull() ?: return null
            return params.takeIf { "code" in it || "error" in it }
        }

        private const val RETURN_URL = "intent://auth-done#Intent;scheme=tubedrive;package=com.tubedrive;end"

        private val SUCCESS_HTML = page(
            "Connected",
            "TubeDrive is now connected to your YouTube channel.",
            badge = """<span class="badge ok"><svg width="18" height="18" viewBox="0 0 24 24"><path d="M5 12.5l4.5 4.5L19 7.5"/></svg></span>""",
        )
        private val ERROR_HTML = page(
            "Sign-in cancelled",
            "Nothing was changed. Go back to TubeDrive to try again.",
            badge = """<span class="badge err"><svg width="18" height="18" viewBox="0 0 24 24"><path d="M12 7v6M12 17h.01"/></svg></span>""",
        )

        private fun page(title: String, text: String, badge: String) = """
            <!doctype html><html lang="en"><head><meta charset="utf-8">
            <meta name="viewport" content="width=device-width,initial-scale=1">
            <title>TubeDrive · $title</title>
            <style>
              :root{--bg:#FFFBFA;--on:#231918;--onv:#534341;--p:#C62828;--onp:#FFFFFF;--ok:#2E6A44;--onok:#FFFFFF;--er:#BA1A1A;--oner:#FFFFFF}
              @media (prefers-color-scheme: dark){:root{--bg:#1A1111;--on:#F1DEDC;--onv:#D8C2BF;--p:#FFB4AB;--onp:#690005;--ok:#96D5A6;--onok:#00391C;--er:#FFB4AB;--oner:#690005}}
              html,body{height:100%}
              body{margin:0;background:var(--bg);color:var(--on);font-family:Roboto,system-ui,sans-serif;
                   display:flex;flex-direction:column;align-items:center;justify-content:center;gap:24px;
                   padding:32px 28px;box-sizing:border-box;text-align:center}
              .icon{position:relative;width:88px;height:88px}
              .icon>svg{border-radius:50%}
              .badge{position:absolute;right:-4px;bottom:-4px;width:36px;height:36px;border-radius:18px;
                     border:3px solid var(--bg);box-sizing:border-box;display:flex;align-items:center;justify-content:center}
              .badge svg{fill:none;stroke:currentColor;stroke-width:3;stroke-linecap:round;stroke-linejoin:round}
              .ok{background:var(--ok);color:var(--onok)} .err{background:var(--er);color:var(--oner)}
              h1{margin:0;font-size:32px;line-height:40px;font-weight:400}
              p{margin:0;font-size:16px;line-height:24px;color:var(--onv)}
              .text{display:flex;flex-direction:column;gap:12px}
              a{display:inline-flex;align-items:center;justify-content:center;height:56px;padding:0 32px;border-radius:28px;
                background:var(--p);color:var(--onp);text-decoration:none;font-size:16px;font-weight:500}
              small{font-size:12px;line-height:16px;color:var(--onv)}
            </style></head><body>
            <div class="icon">
              <svg width="88" height="88" viewBox="18 18 72 72" role="img" aria-label="TubeDrive"><rect width="108" height="108" fill="#C62828"/><rect x="30" y="35" width="48" height="38" rx="9" fill="#FFFFFF"/><path d="M54 64V46M45.5 53.5 54 45l8.5 8.5" fill="none" stroke="#C62828" stroke-width="6" stroke-linecap="round" stroke-linejoin="round"/></svg>
              $badge
            </div>
            <div class="text"><h1>$title</h1><p>$text</p></div>
            <a href="$RETURN_URL">Return to TubeDrive</a>
            <small>You can close this tab afterwards.</small>
            </body></html>
        """.trimIndent()
    }
}
