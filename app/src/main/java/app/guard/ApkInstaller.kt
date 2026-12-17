package app.guard

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL

/** Запасний шлях додавання програми: ставимо в профіль копію її APK, система просить підтвердження. */
object ApkInstaller {
    /** Повертає null, якщо сесію відправлено, інакше причину збою. */
    fun start(context: Context, pkg: String): String? {
        val pm = context.packageManager
        @Suppress("DEPRECATION")
        val info = try {
            pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)
        } catch (e: PackageManager.NameNotFoundException) {
            return "package not found"
        }
        val files = (listOfNotNull(info.sourceDir) + info.splitSourceDirs.orEmpty()).map(::File)
        if (files.isEmpty()) return "no APK files"

        val installer = pm.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(pkg)
            setSize(files.sumOf { it.length() })
        }
        val id = try {
            installer.createSession(params)
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        }

        return try {
            installer.openSession(id).use { session ->
                files.forEachIndexed { index, file ->
                    val name = if (index == 0) "base.apk" else "split_$index.apk"
                    FileInputStream(file).use { input ->
                        session.openWrite(name, 0, file.length()).use { out ->
                            input.copyTo(out)
                            session.fsync(out)
                        }
                    }
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, InstallReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(callback.intentSender)
            }
            null
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            e.message ?: e.javaClass.simpleName
        }
    }

    /** Качає APK оновлення просто в сесію встановлення. Повертає null або причину збою. */
    fun fromUrl(context: Context, url: String): String? {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
        }
        val id = try {
            installer.createSession(params)
        } catch (e: Exception) {
            return e.message ?: e.javaClass.simpleName
        }

        var connection: HttpURLConnection? = null
        return try {
            connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Guard-updater")
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("HTTP ${connection.responseCode}")
            }
            installer.openSession(id).use { session ->
                connection.inputStream.use { input ->
                    session.openWrite("update.apk", 0, -1).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val callback = PendingIntent.getBroadcast(
                    context,
                    id,
                    Intent(context, InstallReceiver::class.java),
                    PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                )
                session.commit(callback.intentSender)
            }
            null
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            e.message ?: e.javaClass.simpleName
        } finally {
            connection?.disconnect()
        }
    }
}
