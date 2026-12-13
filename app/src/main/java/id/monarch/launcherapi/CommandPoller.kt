package id.monarch.launcherapi

import android.app.WallpaperManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Menarik perintah dari server (polling), karena API lokal HP tidak
 * terjangkau dari luar jaringan rumah.
 *
 * Tiap [POLL_INTERVAL_MS] aplikasi mengambil JSON perintah dari
 * [COMMAND_URL] (file command.json di repo GitHub cardinal-launcher).
 * Format:
 *
 * {
 *   "id": 1,
 *   "actions": [
 *     {"type": "wallpaper_color", "color": "#1E88E5"},
 *     {"type": "wallpaper_url",   "url": "https://…/pose.webp"},
 *     {"type": "wallpaper_image", "url": "https://…/pose.webp"},
 *     {"type": "settings", "settings": {"themeColor": "#000000", "columns": 5}},
 *     {"type": "launch", "package": "com.whatsapp"}
 *   ]
 * }
 *
 * Perintah hanya dijalankan bila id-nya lebih besar dari id terakhir yang
 * sudah dijalankan (tersimpan di SharedPreferences), jadi perintah yang
 * sama tidak terulang tiap polling. Untuk perintah baru: naikkan id,
 * commit command.json ke repo.
 *
 * Keamanan: siapa pun yang bisa commit ke repo bisa mengatur launcher ini.
 * Jaga akses tulis repo. URL gambar di perintah diunduh HP apa adanya,
 * hanya pakai sumber yang dipercaya.
 */
class CommandPoller(
    private val context: Context,
    private val settings: LauncherSettings,
) {
    @Volatile
    private var running = false
    private var thread: Thread? = null

    val isRunning: Boolean get() = running

    fun start() {
        if (running) return
        running = true
        thread = Thread {
            while (running) {
                try {
                    pollOnce()
                } catch (e: Exception) {
                    Log.w(TAG, "polling gagal: ${e.message}")
                }
                try {
                    Thread.sleep(POLL_INTERVAL_MS)
                } catch (_: InterruptedException) {
                    break
                }
            }
        }.apply { isDaemon = true; name = "launcher-command-poller"; start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun pollOnce() {
        // Query timestamp + no-cache: raw.githubusercontent di-cache CDN,
        // tanpa ini perintah baru bisa telat terlihat beberapa menit.
        val url = URL("$COMMAND_URL?t=${System.currentTimeMillis()}")
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 10_000
        conn.readTimeout = 15_000
        conn.useCaches = false
        conn.setRequestProperty("Cache-Control", "no-cache")
        conn.setRequestProperty("User-Agent", "launcher-api")
        val body = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        if (conn.responseCode != 200) {
            Log.w(TAG, "command.json HTTP ${conn.responseCode}")
            return
        }
        val json = JSONObject(body)
        val id = json.optLong("id", -1L)
        if (id < 0) {
            Log.w(TAG, "command.json tanpa id valid, diabaikan")
            return
        }
        if (id <= settings.lastCommandId) return // sudah pernah dijalankan

        val actions: JSONArray = when {
            json.has("actions") -> json.getJSONArray("actions")
            json.has("action") -> JSONArray().put(json.getJSONObject("action"))
            else -> JSONArray()
        }
        for (i in 0 until actions.length()) {
            val action = actions.getJSONObject(i)
            try {
                execute(action)
            } catch (e: Exception) {
                // Satu aksi gagal tidak menghentikan aksi lain, dan id tetap
                // dicatat di bawah agar perintah rusak tidak dicoba terus.
                Log.w(TAG, "aksi ${action.optString("type")} gagal: ${e.message}")
            }
        }
        settings.lastCommandId = id
        Log.i(TAG, "perintah id=$id dijalankan (${actions.length()} aksi)")
    }

    private fun execute(action: JSONObject) {
        when (val type = action.getString("type")) {
            "wallpaper_color" ->
                setWallpaperColor(LauncherSettings.parseColor(action.getString("color")))

            // wallpaper_image = alias wallpaper_url (gambar dari URL,
            // mis. pose Cardinal yang di-hosting di repo/Drive).
            "wallpaper_url", "wallpaper_image" ->
                setWallpaperFromUrl(action.getString("url"))

            "settings" -> {
                val s = if (action.has("settings")) action.getJSONObject("settings")
                        else action
                settings.applyJson(s)
            }

            "launch" -> {
                val pkg = action.getString("package")
                val intent = context.packageManager.getLaunchIntentForPackage(pkg)
                    ?: throw IllegalArgumentException("aplikasi tidak ditemukan: $pkg")
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }

            "noop", "none" -> Unit

            else -> throw IllegalArgumentException("type perintah tidak dikenal: $type")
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
        conn.readTimeout = 20_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "launcher-api")
        conn.inputStream.use { input ->
            val bmp = BitmapFactory.decodeStream(input)
                ?: throw IllegalArgumentException("gambar dari URL tidak bisa dibaca")
            WallpaperManager.getInstance(context).setBitmap(bmp)
            bmp.recycle()
        }
    }

    companion object {
        private const val TAG = "CommandPoller"
        const val COMMAND_URL =
            "https://raw.githubusercontent.com/Ferdi-89/cardinal-launcher/main/command.json"
        const val POLL_INTERVAL_MS = 30_000L
    }
}
