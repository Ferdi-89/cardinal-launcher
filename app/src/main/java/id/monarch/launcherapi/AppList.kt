package id.monarch.launcherapi

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Drawable

data class AppEntry(
    val label: String,
    val packageName: String,
    val icon: Drawable,
    val installTime: Long,
)

object AppList {
    fun load(context: Context, settings: LauncherSettings): List<AppEntry> {
        val pm = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolved = pm.queryIntentActivities(intent, 0)
        val seen = mutableSetOf<String>()
        val apps = mutableListOf<AppEntry>()
        for (info in resolved) {
            val pkg = info.activityInfo.packageName
            if (pkg == context.packageName) continue // sembunyikan launcher ini sendiri
            if (!seen.add(pkg)) continue
            val installTime = try {
                pm.getPackageInfo(pkg, 0).firstInstallTime
            } catch (_: Exception) { 0L }
            apps.add(
                AppEntry(
                    label = info.loadLabel(pm).toString(),
                    packageName = pkg,
                    icon = info.loadIcon(pm),
                    installTime = installTime,
                )
            )
        }
        return when (settings.sortOrder) {
            "alpha_desc" -> apps.sortedByDescending { it.label.lowercase() }
            "install_time" -> apps.sortedByDescending { it.installTime }
            else -> apps.sortedBy { it.label.lowercase() }
        }
    }
}
