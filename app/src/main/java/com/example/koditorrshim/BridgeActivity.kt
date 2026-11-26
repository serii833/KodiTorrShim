package com.example.torrshim

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.concurrent.thread

class BridgeActivity : Activity() {

    private val kodiRpcUrl = "http://127.0.0.1:8080/jsonrpc"
    private val kodiPackage = "org.xbmc.kodi"
    private val pluginId = "plugin.video.torrbridge"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val uri: Uri? = intent?.data
        if (uri == null) {
            finish()
            return
        }

        val targetParam = buildLinkParam(uri)
        if (targetParam == null) {
            finish()
            return
        }

        val pluginUrl = "plugin://$pluginId/?link=${URLEncoder.encode(targetParam, "UTF-8")}"

        thread(start = true) {
            try {
                ensureKodiRunning()
                if (waitForKodiRpc(timeoutMs = 15_000)) {
                    sendPlayerOpen(pluginUrl)
                }
            } finally {
                finish()
            }
        }
    }

    private fun buildLinkParam(uri: Uri): String? {
        return when (uri.scheme?.lowercase()) {
            "magnet" -> uri.toString()
            "content", "file" -> {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
                "torrent_b64:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
            else -> uri.toString()
        }
    }

    private fun ensureKodiRunning() {
        val launchIntent = packageManager.getLaunchIntentForPackage(kodiPackage) ?: return
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(launchIntent)
    }

    private fun waitForKodiRpc(timeoutMs: Long): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        val pingPayload = """{"jsonrpc":"2.0","id":1,"method":"JSONRPC.Ping"}"""

        while (System.currentTimeMillis() < deadline) {
            if (postJson(pingPayload) != null) {
                return true
            }
            Thread.sleep(400)
        }
        return false
    }

    private fun sendPlayerOpen(pluginUrl: String) {
        val params = JSONObject().apply {
            put("item", JSONObject().apply {
                put("file", pluginUrl)
            })
        }
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", 1)
            put("method", "Player.Open")
            put("params", params)
        }.toString()

        postJson(payload)
    }

    private fun postJson(body: String): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(kodiRpcUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 1500
                readTimeout = 2000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(body)
                writer.flush()
            }
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader().use { it.readText() }
            } else {
                null
            }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}