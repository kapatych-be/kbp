package by.kbp.schedule

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import java.io.File
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val stableVersion = Regex("""[vV]?(\d{1,9})\.(\d{1,9})(?:\.(\d{1,9}))?""")

internal fun newerRelease(tag: String, installed: String): Boolean {
    fun parts(value: String) = stableVersion.matchEntire(value)?.groupValues?.drop(1)
        ?.map { it.toIntOrNull() ?: 0 }
    val latest = parts(tag) ?: return false
    val current = parts(installed) ?: return false
    val difference = latest.indices.firstOrNull { latest[it] != current[it] } ?: return false
    return latest[difference] > current[difference]
}

internal sealed interface ReleaseResult {
    data class Stable(val tag: String, val apk: ApkAsset? = null) : ReleaseResult
    object Missing : ReleaseResult
    object Limited : ReleaseResult
    object Failed : ReleaseResult
    object Unsupported : ReleaseResult
}

internal fun releaseResult(code: Int, tag: String? = null): ReleaseResult = when (code) {
    200 -> if (tag != null && stableVersion.matches(tag)) ReleaseResult.Stable(tag)
        else ReleaseResult.Unsupported
    404 -> ReleaseResult.Missing
    403, 429 -> ReleaseResult.Limited
    else -> ReleaseResult.Failed
}

internal fun fetchRelease(repo: String): ReleaseResult {
    val request = URL("https://api.github.com/repos/$repo/releases/latest").openConnection() as HttpURLConnection
    return try {
        request.instanceFollowRedirects = false
        request.connectTimeout = 5_000
        request.readTimeout = 8_000
        request.setRequestProperty("Accept","application/vnd.github+json")
        request.setRequestProperty("User-Agent","KBP-Schedule/${BuildConfig.VERSION_NAME}")
        val code = request.responseCode
        if (code != 200) return releaseResult(code)
        val release = JSONObject(request.inputStream.bufferedReader().use { it.readText() })
        if (release.optBoolean("draft") || release.optBoolean("prerelease")) return ReleaseResult.Missing
        val result = releaseResult(code, release.optString("tag_name"))
        if (result !is ReleaseResult.Stable) return result
        val assets = release.optJSONArray("assets") ?: return result
        val candidates = (0 until assets.length()).mapNotNull { i ->
            val item = assets.getJSONObject(i)
            apkAsset(repo, result.tag, item.optString("browser_download_url"), item.optLong("size"), item.optString("digest"))
        }
        result.copy(apk = candidates.singleOrNull())
    } finally {
        request.disconnect()
    }
}

@Composable
internal fun ReleaseCheck(online: Boolean, host: SnackbarHostState, open: () -> Unit) {
    val repo = BuildConfig.RELEASES_REPO
    if (repo.isBlank() || !online) return
    val context = LocalContext.current
    LaunchedEffect(repo) {
        val prefs = context.schedulePrefs
        val key = "checkedRelease:$repo"
        while (true) {
            val now = System.currentTimeMillis()
            val age = now - prefs.getLong(key,0)
            val due = prefs.getLong("until:$repo", 0)
            if (age in 0L until 86_400_000L && (due == 0L || due > now)) {
                delay(minOf(86_400_000L - age, if (due > now) due - now else Long.MAX_VALUE))
                continue
            }
            val response = checkGitHub(repo)
            if (response !is ReleaseResult.Stable && response != ReleaseResult.Missing) {
                delay(3_600_000L)
                continue
            }
            prefs.edit().putLong(key,System.currentTimeMillis()).apply {
                if (due != 0L && due <= now) remove("until:$repo")
            }.apply()
            if (response !is ReleaseResult.Stable) continue
            val tag = response.tag
            if (newerRelease(tag,BuildConfig.VERSION_NAME) && reminderAllowed(tag,
                prefs.getString("skip:$repo", null), prefs.getString("later:$repo", null),
                prefs.getLong("until:$repo", 0), System.currentTimeMillis())) {
                val result = host.showSnackbar("Доступна версия $tag", "Открыть", true, SnackbarDuration.Long)
                if (result == SnackbarResult.ActionPerformed) open()
            }
        }
    }
}

private suspend fun checkGitHub(repo: String) = withContext(Dispatchers.IO) {
    runCatching { fetchRelease(repo) }.getOrDefault(ReleaseResult.Failed)
}

@Composable
internal fun GitHubSheet(online: Boolean, autoCheck: Boolean = false, close: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = BuildConfig.RELEASES_REPO
    val installed = BuildConfig.VERSION_NAME
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ReleaseResult?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var download by remember { mutableStateOf<Job?>(null) }
    var ready by remember { mutableStateOf<File?>(null) }
    var notice by remember { mutableStateOf("") }
    suspend fun check() {
        checking = true
        result = null
        notice = ""
        result = checkGitHub(repo)
        checking = false
    }
    LaunchedEffect(autoCheck) { if (autoCheck && online) check() }
    fun open(suffix: String) {
        val uri = Uri.parse("https://github.com/$repo$suffix")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { android.widget.Toast.makeText(context, "Не удалось открыть GitHub",
                android.widget.Toast.LENGTH_SHORT).show() }
    }
    val available = (result as? ReleaseResult.Stable)?.tag?.takeIf { newerRelease(it, installed) }
    SettingsSheet("GitHub и обновления", close) {
        Text("Пары КБП · Версия $installed", style = MaterialTheme.typography.titleMedium)
        val message = when {
            checking -> "Проверяем обновления…"
            available != null -> "Доступна версия $available"
            !online -> "Нет подключения к сети."
            else -> when (result) {
                null -> "Автоматическая проверка раз в сутки. Установка вручную."
                ReleaseResult.Missing -> "Публичных стабильных релизов не найдено."
                ReleaseResult.Limited -> "GitHub ограничил доступ. Повторите позже."
                ReleaseResult.Failed -> "Не удалось связаться с GitHub. Повторите проверку."
                ReleaseResult.Unsupported -> "Не удалось определить версию релиза."
                is ReleaseResult.Stable -> "Установлена актуальная версия."
            }
        }
        Text(message, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (available != null) {
            val asset = (result as? ReleaseResult.Stable)?.apk
            val file = ready
            when {
                download != null -> {
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                    TextButton({ download?.cancel() }) { Text("Отменить · ${(progress * 100).toInt()}%") }
                }
                file != null -> {
                    Text("Подпись и контрольная сумма проверены. Если Android запросит разрешение, вернитесь сюда и нажмите «Установить» ещё раз.")
                    Button({
                        runCatching { context.installUpdate(file) }
                            .onFailure { notice = "Не удалось запустить установщик. Откройте релиз на GitHub." }
                    }, Modifier.fillMaxWidth()) { Text("Установить") }
                }
                asset != null -> Button({
                    progress = 0f
                    notice = ""
                    download = scope.launch {
                        try {
                            ready = context.downloadUpdate(asset, available) { progress = it }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            notice = "Не удалось скачать или проверить APK. Установка остановлена."
                        } finally { download = null }
                    }
                }, Modifier.fillMaxWidth(), enabled = online) { Text("Скачать обновление") }
                else -> Text("Нет единственного APK с контрольной суммой. Проверьте файлы релиза на GitHub.")
            }
            if (notice.isNotBlank()) Text(notice, color = MaterialTheme.colorScheme.error)
            TextButton({ open("/releases/tag/$available") }) { Text("Открыть релиз $available") }
            if (download == null) {
                TextButton({
                    context.schedulePrefs.edit().remove("skip:$repo").putString("later:$repo", available)
                        .putLong("until:$repo", System.currentTimeMillis() + 86_400_000L)
                        .apply()
                    close()
                }) { Text("Напомнить через сутки") }
                TextButton({
                    context.schedulePrefs.edit().putString("skip:$repo", available).remove("until:$repo").apply()
                    close()
                }) { Text("Пропустить $available") }
            }
        }
        OutlinedButton(onClick = {
            ready = null
            scope.launch { check() }
        }, enabled = online && !checking && download == null, modifier = Modifier.fillMaxWidth()) {
            Text("Проверить обновления")
        }
        Column {
            TextButton({ open("") }) { Text("Репозиторий · $repo") }
            TextButton({ open("/releases") }) { Text("Все релизы") }
            TextButton({ open("/issues") }) { Text("Сообщить о проблеме") }
        }
    }
}
