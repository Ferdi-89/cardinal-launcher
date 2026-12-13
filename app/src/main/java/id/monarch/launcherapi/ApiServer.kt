package id.monarch.launcherapi

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executors

/**
 * Server HTTP lokal sederhana pakai ServerSocket (tanpa dependensi).
 *
 * Keamanan:
 * - Semua endpoint /api/ wajib header `X-Api-Token: <token>` atau
 *   `Authorization: Bearer <token>`. Token tampil di layar launcher.
 * - Hanya untuk jaringan lokal (Wi-Fi rumah). Jangan port-forward ke internet.
 */
class ApiServer(
    private val context: Context,
    private val settings: LauncherSettings,
) {
    @Volatile
    private var serverSocket: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    val isRunning: Boolean get() = serverSocket?.isClosed == false

    fun start() {
        if (isRunning) return
        val socket = ServerSocket(settings.port)
        serverSocket = socket
        Thread {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    pool.execute { handle(client) }
                } catch (_: Exception) {
                    break
                }
            }
        }.apply { isDaemon = true; name = "launcher-api-server"; start() }
    }

    fun stop() {
        try { serverSocket?.close() } catch (_: Exception) {}
        serverSocket = null
    }

    private data class Request(
        val method: String,
        val path: String,
        val headers: Map<String, String>,
        val body: String,
    )

    private fun handle(client: Socket) {
        client.use { sock ->
            try {
                val req = readRequest(sock) ?: return
                val (code, json) = route(req)
                writeResponse(sock, code, json.toString())
            } catch (e: Exception) {
                try {
                    writeResponse(sock, 500, JSONObject().put("error", e.message ?: "error").toString())
                } catch (_: Exception) {}
            }
        }
    }

    private fun readRequest(sock: Socket): Request? {
        val reader = BufferedReader(InputStreamReader(sock.getInputStream(), Charsets.UTF_8))
        val firstLine = reader.readLine() ?: return null
        val parts = firstLine.split(" ")
        if (parts.size < 2) return null
        val headers = mutableMapOf<String, String>()
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            val idx = line.indexOf(':')
            if (idx > 0) headers[line.substring(0, idx).trim().lowercase()] =
                line.substring(idx + 1).trim()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        val body = if (length > 0) {
            val buf = CharArray(length)
            var read = 0
            while (read < length) {
                val n = reader.read(buf, read, length - read)
                if (n < 0) break
                read += n
            }
            String(buf, 0, read)
        } else ""
        return Request(parts[0].uppercase(), parts[1].substringBefore('?'), headers, body)
    }

    private fun writeResponse(sock: Socket, code: Int, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        val head = "HTTP/1.1 $code ${statusText(code)}\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        val out = sock.getOutputStream()
        out.write(head.toByteArray(Charsets.UTF_8))
        out.write(bytes)
        out.flush()
    }

    private fun statusText(code: Int) = when (code) {
        200 -> "OK"; 400 -> "Bad Request"; 401 -> "Unauthorized"
        404 -> "Not Found"; else -> "Internal Server Error"
    }

    private fun authorized(req: Request): Boolean {
        val token = settings.token
        val header = req.headers["x-api-token"]
            ?: req.headers["authorization"]?.removePrefix("Bearer ")?.trim()
        return header != null && constantTimeEquals(header, token)
    }

    private fun constantTimeEquals(a: String, b: String): Boolean {
        if (a.length != b.length) return false
        var diff = 0
        for (i in a.indices) diff = diff or (a[i].code xor b[i].code)
        return diff == 0
    }

    private fun route(req: Request): Pair<Int, JSONObject> {
        if (req.path == "/" || req.path == "/api/health") {
            return 200 to JSONObject().put("ok", true).put("app", "launcher-api")
        }
        if (!req.path.startsWith("/api/")) {
            return 404 to JSONObject().put("error", "endpoint tidak ditemukan")
        }
        if (!authorized(req)) {
            return 401 to JSONObject().put("error", "token salah / tidak ada (header X-Api-Token)")
        }
        return try {
            when {
                req.method == "GET" && req.path == "/api/status" -> 200 to JSONObject()
                    .put("ok", true)
                    .put("settings", settings.toJson())

                req.method == "GET" && req.path == "/api/settings" ->
                    200 to settings.toJson()

                req.method == "POST" && req.path == "/api/settings" -> {
                    settings.applyJson(JSONObject(req.body))
                    200 to JSONObject().put("ok", true).put("settings", settings.toJson())
                }

                req.method == "POST" && req.path == "/api/wallpaper/color" -> {
                    val color = LauncherSettings.parseColor(
                        JSONObject(req.body).getString("color")
                    )
                    setWallpaperColor(color)
                    200 to JSONObject().put("ok", true)
                        .put("wallpaperColor", LauncherSettings.hex(color))
                }

                req.method == "POST" && req.path == "/api/wallpaper/url" -> {
                    val url = JSONObject(req.body).getString("url")
                    setWallpaperFromUrl(url)
                    200 to JSONObject().put("ok", true).put("wallpaperUrl", url)
                }

                // Upload gambar langsung (base64), mis. foto pose Cardinal
                // dari file lokal tanpa perlu hosting URL dulu.
                req.method == "POST" && req.path == "/api/wallpaper/image" -> {
                    val raw = JSONObject(req.body).getString("imageBase64")
                    val b64 = raw.substringAfter("base64,", raw)
                    val bytes = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                        ?: throw IllegalArgumentException("gambar base64 tidak bisa dibaca")
                    WallpaperManager.getInstance(context).setBitmap(bmp)
                    bmp.recycle()
                    200 to JSONObject().put("ok", true).put("wallpaper", "image")
                }

                req.method == "GET" && req.path == "/api/apps" -> {
                    val apps = JSONArray()
                    AppList.load(context, settings).forEach { app ->
                        apps.put(JSONObject()
                            .put("label", app.label)
                            .put("package", app.packageName))
                    }
                    200 to JSONObject().put("apps", apps)
                }

                req.method == "POST" && req.path == "/api/apps/launch" -> {
                    val pkg = JSONObject(req.body).getString("package")
                    val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                        ?: return 404 to JSONObject().put("error", "aplikasi tidak ditemukan: $pkg")
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                    200 to JSONObject().put("ok", true).put("launched", pkg)
                }

                else -> 404 to JSONObject().put("error", "endpoint tidak ditemukan")
            }
        } catch (e: IllegalArgumentException) {
            400 to JSONObject().put("error", e.message ?: "request tidak valid")
        }
    }

    private fun setWallpaperColor(color: Int) {
        val wm = WallpaperManager.getInstance(context)
        val w = wm.desiredMinimumWidth.coerceAtLeast(720)
        val h = wm.desiredMinimumHeight.coerceAtLeast(1280)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(color)
        wm.setBitmap(bmp)
        bmp.recycle()
    }

    private fun setWallpaperFromUrl(url: String) {
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "url harus http(s)"
        }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.inputStream.use { input ->
            val bmp = BitmapFactory.decodeStream(input)
                ?: throw IllegalArgumentException("gambar dari URL tidak bisa dibaca")
            WallpaperManager.getInstance(context).setBitmap(bmp)
            bmp.recycle()
        }
    }
}
