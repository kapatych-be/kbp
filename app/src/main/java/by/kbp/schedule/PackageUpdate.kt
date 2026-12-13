package by.kbp.schedule

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.*
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

internal data class ApkAsset(val url: String, val size: Long, val sha: String)

internal fun apkAsset(repo: String, tag: String, url: String, size: Long, digest: String): ApkAsset? {
    val prefix = "https://github.com/$repo/releases/download/$tag/"
    if (!url.startsWith(prefix) || !Regex("[A-Za-z0-9._-]+[.]apk").matches(url.removePrefix(prefix))) return null
    if (size !in 1L..100_000_000L || !Regex("sha256:[a-f0-9]{64}").matches(digest)) return null
    return ApkAsset(url, size, digest.substringAfter(':'))
}

private fun connection(asset: ApkAsset): HttpURLConnection {
    var url = URL(asset.url)
    repeat(5) {
        require(url.protocol == "https" && url.port in listOf(-1,443) &&
            (url.host == "github.com" || url.host.endsWith(".githubusercontent.com")))
        val request = url.openConnection() as HttpURLConnection
        try {
            request.instanceFollowRedirects = false
            request.connectTimeout = 8000
            request.readTimeout = 15000
            request.setRequestProperty("Accept-Encoding", "identity")
            when (request.responseCode) {
                200 -> return request
                301,302,303,307,308 -> url = URL(url, request.getHeaderField("Location"))
                else -> error("HTTP ${request.responseCode}")
            }
        } catch (e: Exception) {
            request.disconnect()
            throw e
        }
        request.disconnect()
    }
    error("Too many redirects")
}

@Suppress("DEPRECATION")
internal fun Context.verifyUpdate(file: File, tag: String): Boolean {
    val pm = packageManager
    val current = pm.getPackageInfo(packageName, PackageManager.GET_SIGNATURES)
    val next = pm.getPackageArchiveInfo(file.absolutePath, PackageManager.GET_SIGNATURES) ?: return false
    val signers = current.signatures?.toSet().orEmpty()
    return signers.isNotEmpty() && signers == next.signatures?.toSet() &&
        next.packageName == packageName && next.versionCode > current.versionCode &&
        next.versionName == tag.removePrefix("v").removePrefix("V") &&
        newerRelease(tag, BuildConfig.VERSION_NAME)
}

internal suspend fun Context.fetchApk(asset: ApkAsset, progress: (Float) -> Unit): File =
    withContext(Dispatchers.IO) {
        val folder = File(cacheDir, "updates").apply { mkdirs() }
        val file = File.createTempFile("kbp-", ".apk", folder)
        var complete = false
        try {
            val request = connection(asset)
            val hash = MessageDigest.getInstance("SHA-256")
            var total = 0L
            try {
                request.inputStream.use { input ->
                    file.outputStream().use { output ->
                        val block = ByteArray(65536)
                        var last = -1L
                        while (true) {
                            ensureActive()
                            val n = input.read(block)
                            if (n < 0) break
                            total += n
                            check(total <= asset.size)
                            hash.update(block, 0, n)
                            output.write(block, 0, n)
                            val percent = total * 100 / asset.size
                            if (percent != last) {
                                last = percent
                                withContext(Dispatchers.Main) { progress(total.toFloat() / asset.size) }
                            }
                        }
                    }
                }
            } finally { request.disconnect() }
            check(total == asset.size && hash.digest().joinToString("") { "%02x".format(it) } == asset.sha)
            ensureActive()
            complete = true
            file
        } finally { if (!complete) file.delete() }
    }

internal suspend fun Context.downloadUpdate(asset: ApkAsset, tag: String, progress: (Float) -> Unit): File {
    val file = fetchApk(asset, progress)
    try {
        check(withContext(Dispatchers.IO) { verifyUpdate(file, tag) })
        return file
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}

internal fun Context.installUpdate(file: File) {
    check(file.isFile)
    if (!packageManager.canRequestPackageInstalls()) {
        startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:$packageName")))
        return
    }
    val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
    startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
}
