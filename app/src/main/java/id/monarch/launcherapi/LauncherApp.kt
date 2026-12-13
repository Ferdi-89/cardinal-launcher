package id.monarch.launcherapi

import android.app.Application

class LauncherApp : Application() {
    lateinit var settings: LauncherSettings
        private set
    lateinit var apiServer: ApiServer
        private set

    override fun onCreate() {
        super.onCreate()
        settings = LauncherSettings(this)
        apiServer = ApiServer(this, settings)
        // Server jalan selama proses launcher hidup (proses HOME biasanya
        // dipertahankan sistem). Bila proses dimatikan, buka launcher lagi.
        try {
            apiServer.start()
        } catch (_: Exception) {
            // Port bentrok dll: launcher tetap jalan tanpa API.
        }
    }
}
