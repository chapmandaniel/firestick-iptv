package com.example.firetvmovies.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.firetvmovies.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** The newest published build, as described by version.json next to the APK. */
data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val sha256: String?) {
    val isNewer: Boolean get() = versionCode > BuildConfig.VERSION_CODE
}

class UpdateException(message: String) : Exception(message)

/** Finds, downloads and hands over a newer build of the app. */
object Updater {
    /** Where version.json lives. Tests point this at a local server. */
    @Volatile var infoUrl: String = BuildConfig.UPDATE_URL

    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun parse(text: String, infoUrl: String): UpdateInfo {
        val root = try {
            Json.parseToJsonElement(text) as? JsonObject
        } catch (e: Exception) {
            null
        } ?: throw UpdateException("The update information couldn't be read")
        fun str(key: String) = (root[key] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        val code = str("versionCode")?.toIntOrNull() ?: throw UpdateException("The update information has no version")
        val apk = str("apk") ?: "my-movies.apk"
        // A bare file name sits next to version.json.
        val url = if ("://" in apk) apk else infoUrl.substringBeforeLast('/') + "/" + apk
        return UpdateInfo(code, str("versionName") ?: code.toString(), url, str("sha256")?.lowercase())
    }

    /** Downloads the APK into the app's cache and checks it arrived intact. */
    suspend fun download(context: Context, info: UpdateInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val file = File(dir, "update-${info.versionCode}.apk")
            val digest = MessageDigest.getInstance("SHA-256")
            try {
                http.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { resp ->
                    if (!resp.isSuccessful) throw UpdateException("The download failed with error ${resp.code}")
                    val body = resp.body ?: throw UpdateException("The download was empty")
                    val total = body.contentLength()
                    var done = 0L
                    body.byteStream().use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                out.write(buffer, 0, n)
                                digest.update(buffer, 0, n)
                                done += n
                                if (total > 0) onProgress(done.toFloat() / total)
                            }
                        }
                    }
                }
            } catch (e: IOException) {
                file.delete()
                throw UpdateException("The download failed (${e.message ?: "network error"})")
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            if (info.sha256 != null && info.sha256 != actual) {
                file.delete()
                throw UpdateException("The download didn't match the published file. Try again in a few minutes.")
            }
            file
        }

    /** True when this device lets the app start an install. Older Fire TVs have one switch for all apps. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    /** Opens the system page where installs from this app are allowed. Returns false if there isn't one. */
    fun openInstallPermission(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        return try {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /** Hands the downloaded APK to the system installer, which asks the viewer to confirm. */
    fun install(context: Context, apk: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.update", apk)
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            throw UpdateException("This device has no installer the app can open")
        }
    }
}
