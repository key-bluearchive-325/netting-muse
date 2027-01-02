package dev.netting.muse

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val version: String, val apkUrl: String, val notes: String)

/** Compares dotted version names, ignoring any "-suffix". */
fun isNewerVersion(latest: String, current: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").substringBefore("-")
        .split(".").map { it.toIntOrNull() ?: 0 }
    val a = parts(latest)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    // Same base version: a plain release beats a suffixed build (0.3.1 > 0.3.1-01),
    // and a higher suffix wins (0.2.3-02 > 0.2.3-01).
    fun suffix(v: String) = v.substringAfter("-", "").toIntOrNull() ?: Int.MAX_VALUE
    return suffix(latest) > suffix(current)
}

fun currentVersion(context: Context): String = try {
    @Suppress("DEPRECATION")
    context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
} catch (e: Exception) {
    "0"
}

/** Checks GitHub Releases for a newer Netting. Null when up to date. */
suspend fun checkForUpdate(context: Context): UpdateInfo? = withContext(Dispatchers.IO) {
    val conn = URL(
        "https://api.github.com/repos/key-bluearchive-325/netting-muse/releases/latest"
    ).openConnection() as HttpURLConnection
    conn.setRequestProperty("Accept", "application/vnd.github+json")
    conn.connectTimeout = 10_000
    conn.readTimeout = 10_000
    val body = conn.inputStream.bufferedReader().use { it.readText() }
    val json = JSONObject(body)
    val tag = json.optString("tag_name").removePrefix("v")
    if (tag.isBlank() || !isNewerVersion(tag, currentVersion(context))) {
        return@withContext null
    }
    val assets = json.optJSONArray("assets")
    var apkUrl = ""
    if (assets != null) {
        for (i in 0 until assets.length()) {
            val asset = assets.getJSONObject(i)
            val url = asset.optString("browser_download_url")
            if (url.endsWith(".apk")) {
                apkUrl = url
                break
            }
        }
    }
    if (apkUrl.isBlank()) return@withContext null
    UpdateInfo(tag, apkUrl, json.optString("body").trim())
}

/** Downloads the APK and opens the system installer. */
suspend fun downloadAndInstall(context: Context, info: UpdateInfo) =
    withContext(Dispatchers.IO) {
        val file = File(context.cacheDir, "Netting-${info.version}.apk")
        var url = URL(info.apkUrl)
        var redirects = 0
        while (true) {
            val conn = url.openConnection() as HttpURLConnection
            conn.instanceFollowRedirects = false
            conn.connectTimeout = 15_000
            conn.readTimeout = 60_000
            val code = conn.responseCode
            if (code in 300..399 && redirects < 5) {
                url = URL(conn.getHeaderField("Location"))
                redirects++
                continue
            }
            conn.inputStream.use { input ->
                file.outputStream().use { output -> input.copyTo(output) }
            }
            break
        }
        val uri = FileProvider.getUriForFile(
            context, "${context.packageName}.fileprovider", file
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
