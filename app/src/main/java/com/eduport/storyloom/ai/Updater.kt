package com.eduport.storyloom.ai

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import com.eduport.storyloom.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** A newer StoryLoom release found on GitHub. */
data class UpdateInfo(val version: String, val build: Int, val apkUrl: String, val notes: String, val sizeMb: Long)

/**
 * In-app updates: checks the GitHub releases of the StoryLoom branch, downloads the new APK with
 * DownloadManager and opens Android's installer. Works because every build is signed with the
 * same StoryLoom key, so the new version installs over the old one and keeps everything.
 */
class Updater(private val context: Context) {

    private val dm = context.getSystemService(DownloadManager::class.java)
    private val sp = context.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private val file: File get() = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "StoryLoom-update.apk")

    var lastCheck: Long
        get() = sp.getLong("last_check", 0L)
        private set(v) = sp.edit().putLong("last_check", v).apply()

    /** Returns the newest release if it is newer than this app, else null. Throws on network errors. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val conn = URL("https://api.github.com/repos/$REPO/releases?per_page=15").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        val body = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
        lastCheck = System.currentTimeMillis()
        val arr = JSONArray(body)
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (r.optBoolean("prerelease") || r.optBoolean("draft") || !tag.startsWith("storyloom-v")) continue
            val assets = r.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: continue
            val version = tag.removePrefix("storyloom-v").substringBefore("-build")
            val build = tag.substringAfter("-build", "0").toIntOrNull() ?: 0
            // The first matching release is the newest one.
            return@withContext if (isNewer(version, BuildConfig.VERSION_NAME)) UpdateInfo(
                version, build, apk.getString("browser_download_url"),
                r.optString("body").trim(), apk.optLong("size") / 1_048_576,
            ) else null
        }
        null
    }

    fun download(info: UpdateInfo) {
        cancel()
        file.delete()
        val req = DownloadManager.Request(Uri.parse(info.apkUrl))
            .setTitle("StoryLoom v${info.version}")
            .setDescription("Downloading update")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(file))
        sp.edit().putLong("dl_id", dm.enqueue(req)).apply()
    }

    fun cancel() {
        val id = sp.getLong("dl_id", -1L)
        if (id >= 0) runCatching { dm.remove(id) }
        sp.edit().putLong("dl_id", -1L).apply()
    }

    /** Download progress 0..1, 1f when finished, or null when not downloading / failed. */
    fun progress(): Float? {
        val id = sp.getLong("dl_id", -1L)
        if (id < 0) return if (file.exists() && file.length() > 1_000_000) 1f else null
        dm.query(DownloadManager.Query().setFilterById(id))?.use { c ->
            if (!c.moveToFirst()) return null
            val status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (status) {
                DownloadManager.STATUS_SUCCESSFUL -> { sp.edit().putLong("dl_id", -1L).apply(); 1f }
                DownloadManager.STATUS_FAILED -> { sp.edit().putLong("dl_id", -1L).apply(); null }
                else -> if (total > 0) (done.toFloat() / total).coerceAtMost(0.99f) else 0f
            }
        }
        return null
    }

    /** Opens Android's installer. First time, Android asks to allow installs from StoryLoom. */
    fun install(): String? {
        if (!file.exists()) return "The update file is missing. Download it again."
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return "Allow “Install unknown apps” for StoryLoom, then tap Install again."
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        context.startActivity(Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        })
        return null
    }

    companion object {
        const val REPO = "jessal-eduport/111"

        /** "2.10.0" > "2.9.1". */
        fun isNewer(a: String, b: String): Boolean {
            val x = a.split(".").map { it.toIntOrNull() ?: 0 }
            val y = b.split(".").map { it.toIntOrNull() ?: 0 }
            for (i in 0 until maxOf(x.size, y.size)) {
                val d = x.getOrElse(i) { 0 } - y.getOrElse(i) { 0 }
                if (d != 0) return d > 0
            }
            return false
        }
    }
}
