package app.guard

import android.content.Context
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Перевірка оновлень через GitHub Releases публічного репозиторію. */
object Updater {
    private const val REPO = "modaandmeliss-droid/Guard"
    private const val AUTO = "auto_update"
    private const val LAST_CHECK = "update_last_check"
    private const val DISMISSED = "update_dismissed"
    const val CHECK_INTERVAL_MS = 12 * 60 * 60 * 1000L

    class Release(val version: String, val notes: String, val apkUrl: String)

    private fun prefs(context: Context) = context.getSharedPreferences("guard_settings", Context.MODE_PRIVATE)

    fun current(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    fun isAuto(context: Context) = prefs(context).getBoolean(AUTO, true)

    fun setAuto(context: Context, on: Boolean) = prefs(context).edit().putBoolean(AUTO, on).apply()

    fun dueForAutoCheck(context: Context): Boolean =
        isAuto(context) && System.currentTimeMillis() - prefs(context).getLong(LAST_CHECK, 0) > CHECK_INTERVAL_MS

    fun markChecked(context: Context) = prefs(context).edit().putLong(LAST_CHECK, System.currentTimeMillis()).apply()

    fun isDismissed(context: Context, version: String) = prefs(context).getString(DISMISSED, null) == version

    fun dismiss(context: Context, version: String) = prefs(context).edit().putString(DISMISSED, version).apply()

    /** Остання версія з GitHub або null, якщо перевірити не вдалося. */
    fun latest(): Release? {
        val connection = try {
            URL("https://api.github.com/repos/$REPO/releases/latest").openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return null
        }
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 10_000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Guard-updater")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) return null
            val json = JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
            val assets = json.getJSONArray("assets")
            var apk: String? = null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                if (asset.getString("name").endsWith(".apk")) {
                    apk = asset.getString("browser_download_url")
                    break
                }
            }
            apk?.let { Release(json.getString("tag_name").removePrefix("v"), json.optString("body"), it) }
        } catch (e: Exception) {
            null
        } finally {
            connection.disconnect()
        }
    }

    fun isNewer(latest: String, current: String): Boolean {
        val a = parts(latest)
        val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    private fun parts(version: String): List<Int> =
        version.split('.').map { part -> part.takeWhile { it.isDigit() }.toIntOrNull() ?: 0 }
}
