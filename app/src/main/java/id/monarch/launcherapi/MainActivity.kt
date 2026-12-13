package id.monarch.launcherapi

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.NetworkInterface

class MainActivity : Activity() {

    private val app get() = application as LauncherApp
    private lateinit var root: LinearLayout
    private lateinit var grid: GridView
    private lateinit var footer: TextView
    private var apps: List<AppEntry> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        grid = GridView(this).apply {
            horizontalSpacing = dp(8)
            verticalSpacing = dp(16)
            setPadding(dp(16), dp(48), dp(16), dp(16))
            clipToPadding = false
            setOnItemClickListener { _, _, position, _ -> launch(apps[position]) }
        }
        footer = TextView(this).apply {
            textSize = 11f
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(4), dp(8), dp(12))
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(grid, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(footer)
        }
        setContentView(root)

        app.settings.onChanged = { runOnUiThread { refresh() } }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (!app.apiServer.isRunning) {
            try { app.apiServer.start() } catch (_: Exception) {}
        }
        if (!app.commandPoller.isRunning) app.commandPoller.start()
        refresh()
    }

    override fun onBackPressed() {
        // Launcher: tombol Back tidak melakukan apa-apa.
    }

    private fun refresh() {
        val s = app.settings
        requestedOrientation = when (s.orientation) {
            "portrait" -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        root.setBackgroundColor(s.themeColor)
        grid.numColumns = s.columns
        apps = AppList.load(this, s)
        grid.adapter = AppAdapter()
        footer.setTextColor(s.textColor)
        footer.text = "API http://${localIp() ?: "?"}:${s.port}  •  token: ${s.token}"
    }

    private fun launch(entry: AppEntry) {
        val intent = packageManager.getLaunchIntentForPackage(entry.packageName) ?: return
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
    }

    private fun localIp(): String? = try {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it.hostAddress?.contains(':') == false }
            ?.hostAddress
    } catch (_: Exception) { null }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private inner class AppAdapter : BaseAdapter() {
        override fun getCount() = apps.size
        override fun getItem(position: Int) = apps[position]
        override fun getItemId(position: Int) = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val s = app.settings
            val entry = apps[position]
            val cell = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(4), dp(4), dp(4), dp(4))
            }
            val icon = ImageView(this@MainActivity).apply {
                setImageDrawable(entry.icon)
                layoutParams = LinearLayout.LayoutParams(dp(s.iconSizeDp), dp(s.iconSizeDp))
            }
            cell.addView(icon)
            if (s.showLabels) {
                cell.addView(TextView(this@MainActivity).apply {
                    text = entry.label
                    textSize = 12f
                    maxLines = 1
                    ellipsize = android.text.TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER
                    setTextColor(s.textColor)
                    setPadding(0, dp(4), 0, 0)
                })
            }
            return cell
        }
    }
}
