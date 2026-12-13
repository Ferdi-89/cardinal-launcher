package id.monarch.launcherapi

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import org.json.JSONObject
import java.security.SecureRandom

/**
 * Semua pengaturan launcher + token API, disimpan di SharedPreferences.
 * [onChanged] dipanggil setiap ada perubahan (dari API) supaya UI refresh.
 */
class LauncherSettings(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("launcher_api", Context.MODE_PRIVATE)

    @Volatile
    var onChanged: (() -> Unit)? = null

    var themeColor: Int
        get() = prefs.getInt(KEY_THEME, Color.rgb(18, 18, 24))
        set(v) = put { putInt(KEY_THEME, v) }

    var textColor: Int
        get() = prefs.getInt(KEY_TEXT, Color.WHITE)
        set(v) = put { putInt(KEY_TEXT, v) }

    var columns: Int
        get() = prefs.getInt(KEY_COLUMNS, 4).coerceIn(2, 8)
        set(v) = put { putInt(KEY_COLUMNS, v.coerceIn(2, 8)) }

    var showLabels: Boolean
        get() = prefs.getBoolean(KEY_LABELS, true)
        set(v) = put { putBoolean(KEY_LABELS, v) }

    /** "alpha" | "alpha_desc" | "install_time" */
    var sortOrder: String
        get() = prefs.getString(KEY_SORT, "alpha") ?: "alpha"
        set(v) = put { putString(KEY_SORT, v) }

    /** "auto" | "portrait" | "landscape" */
    var orientation: String
        get() = prefs.getString(KEY_ORIENTATION, "portrait") ?: "portrait"
        set(v) = put { putString(KEY_ORIENTATION, v) }

    var iconSizeDp: Int
        get() = prefs.getInt(KEY_ICON, 56).coerceIn(32, 96)
        set(v) = put { putInt(KEY_ICON, v.coerceIn(32, 96)) }

    /** Id perintah server terakhir yang sudah dijalankan (polling command.json). */
    var lastCommandId: Long
        get() = prefs.getLong(KEY_LAST_COMMAND, 0L)
        set(v) { prefs.edit().putLong(KEY_LAST_COMMAND, v).apply() }

    var port: Int
        get() = prefs.getInt(KEY_PORT, DEFAULT_PORT)
        set(v) = put { putInt(KEY_PORT, v) }

    /** Token API: dibuat sekali, tampil di layar launcher. */
    val token: String
        get() {
            var t = prefs.getString(KEY_TOKEN, null)
            if (t.isNullOrEmpty()) {
                val bytes = ByteArray(16)
                SecureRandom().nextBytes(bytes)
                t = bytes.joinToString("") { "%02x".format(it) }
                prefs.edit().putString(KEY_TOKEN, t).apply()
            }
            return t
        }

    fun regenerateToken(): String {
        prefs.edit().remove(KEY_TOKEN).apply()
        return token
    }

    private inline fun put(block: SharedPreferences.Editor.() -> Unit) {
        prefs.edit().apply(block).apply()
        onChanged?.invoke()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("themeColor", hex(themeColor))
        put("textColor", hex(textColor))
        put("columns", columns)
        put("showLabels", showLabels)
        put("sortOrder", sortOrder)
        put("orientation", orientation)
        put("iconSizeDp", iconSizeDp)
        put("port", port)
        put("lastCommandId", lastCommandId)
    }

    /** Terapkan JSON parsial dari API. Melempar IllegalArgumentException bila nilai invalid. */
    fun applyJson(json: JSONObject) {
        if (json.has("themeColor")) themeColor = parseColor(json.getString("themeColor"))
        if (json.has("textColor")) textColor = parseColor(json.getString("textColor"))
        if (json.has("columns")) columns = json.getInt("columns")
        if (json.has("showLabels")) showLabels = json.getBoolean("showLabels")
        if (json.has("iconSizeDp")) iconSizeDp = json.getInt("iconSizeDp")
        if (json.has("sortOrder")) {
            val v = json.getString("sortOrder")
            require(v in SORTS) { "sortOrder harus salah satu dari $SORTS" }
            sortOrder = v
        }
        if (json.has("orientation")) {
            val v = json.getString("orientation")
            require(v in ORIENTATIONS) { "orientation harus salah satu dari $ORIENTATIONS" }
            orientation = v
        }
    }

    companion object {
        const val DEFAULT_PORT = 8765
        val SORTS = setOf("alpha", "alpha_desc", "install_time")
        val ORIENTATIONS = setOf("auto", "portrait", "landscape")

        private const val KEY_THEME = "theme_color"
        private const val KEY_TEXT = "text_color"
        private const val KEY_COLUMNS = "columns"
        private const val KEY_LABELS = "show_labels"
        private const val KEY_SORT = "sort_order"
        private const val KEY_ORIENTATION = "orientation"
        private const val KEY_ICON = "icon_size_dp"
        private const val KEY_PORT = "port"
        private const val KEY_LAST_COMMAND = "last_command_id"
        private const val KEY_TOKEN = "api_token"

        fun hex(color: Int): String = String.format("#%06X", 0xFFFFFF and color)

        fun parseColor(s: String): Int = try {
            Color.parseColor(if (s.startsWith("#")) s else "#$s")
        } catch (e: Exception) {
            throw IllegalArgumentException("Warna tidak valid: $s (pakai format #RRGGBB)")
        }
    }
}
