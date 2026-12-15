package com.eduport.storyloom.ai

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

    private val sp = context.getSharedPreferences("updater", Context.MODE_PRIVATE)
    private val file: File get() = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "StoryLoom-update.apk")

    var lastCheck: Long
        get() = sp.getLong("last_check", 0L)
        private set(v) = sp.edit().putLong("last_check", v).apply()

    /** Returns the newest release if it is newer than this app, else null. Throws on network errors. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) { NetUse.during("Checking for updates") { checkInner() } }

    private fun checkInner(): UpdateInfo? = run {
        val conn = URL("https://api.github.com/repos/$REPO/releases?per_page=60").openConnection() as HttpURLConnection
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.connectTimeout = 15_000; conn.readTimeout = 20_000
        val body = try { conn.inputStream.bufferedReader().readText() } finally { conn.disconnect() }
        lastCheck = System.currentTimeMillis()
        val arr = JSONArray(body)
        // GitHub may list releases by name, not date ("v2.9.0" before "v2.10.0"), so pick the highest version.
        var best: UpdateInfo? = null
        for (i in 0 until arr.length()) {
            val r = arr.getJSONObject(i)
            val tag = r.optString("tag_name")
            if (r.optBoolean("prerelease") || r.optBoolean("draft") || !tag.startsWith("storyloom-v")) continue
            val assets = r.optJSONArray("assets") ?: continue
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name").endsWith(".apk") } ?: continue
            val version = tag.removePrefix("storyloom-v").substringBefore("-build")
            val build = tag.substringAfter("-build", "0").toIntOrNull() ?: 0
            val cur = best
            if (cur == null || isNewer(version, cur.version) || (version == cur.version && build > cur.build)) {
                best = UpdateInfo(version, build, apk.getString("browser_download_url"), r.optString("body").trim(), apk.optLong("size") / 1_048_576)
            }
        }
        best?.takeIf { isNewer(it.version, BuildConfig.VERSION_NAME) }
    }

    /** Which version the downloaded file is, so an old download isn't installed by mistake. */
    private var fileVersion: String
        get() = sp.getString("file_version", "") ?: ""
        set(v) = sp.edit().putString("file_version", v).apply()

    fun download(info: UpdateInfo) {
        FileDownloader.cancel(ID)
        FileDownloader.clearStatus(ID)
        file.delete()
        fileVersion = info.version
        FileDownloader.start(context, ID, "StoryLoom v${info.version}", info.apkUrl, file)
    }

    /** Download progress 0..1, 1f when finished, or null when not downloading / failed. */
    fun progress(info: UpdateInfo): Float? = when (val st = FileDownloader.status(ID)) {
        is FileDownloader.Status.Running -> if (st.total > 0) (st.done.toFloat() / st.total).coerceAtMost(0.99f) else 0f
        FileDownloader.Status.Finished -> 1f
        is FileDownloader.Status.Failed -> null
        null -> if (fileVersion == info.version && file.exists() && file.length() > 1_000_000) 1f else null
    }

    /** "45 MB of 152 MB • 3.1 MB/s • 35 s left" while downloading. */
    fun detail(): String = (FileDownloader.status(ID) as? FileDownloader.Status.Running)?.let { r ->
        r.waiting ?: "${FileDownloader.mb(r.done)}" + (if (r.total > 0) " of ${FileDownloader.mb(r.total)}" else "") +
            " • ${FileDownloader.speed(r.bytesPerSec)} • ${FileDownloader.timeLeft(r.done, r.total, r.bytesPerSec)}"
    } ?: ""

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
        private const val ID = "app-update"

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
