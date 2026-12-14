package by.kbp.schedule

import android.content.Intent
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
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
    data class Stable(val tag: String, val apk: ApkAsset? = null, val notes: String = "") : ReleaseResult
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
        val assets = release.optJSONArray("assets") ?: return result.copy(notes = releaseNotes(release.optString("body")))
        val candidates = (0 until assets.length()).mapNotNull { i ->
            val item = assets.getJSONObject(i)
            apkAsset(repo, result.tag, item.optString("browser_download_url"), item.optLong("size"), item.optString("digest"))
        }
        result.copy(apk = candidates.singleOrNull(),notes = releaseNotes(release.optString("body")))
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
            val response = context.checkGitHub(repo,force = true)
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

internal fun releaseNotes(body:String):String = body.take(8000).lineSequence()
    .takeWhile { !it.trim().startsWith("## Установка",ignoreCase = true) }
    .map { it.trim().removePrefix("- ").removePrefix("* ").replace("**","").replace("`","") }
    .filter { it.isNotBlank() && !it.startsWith("#") && it != "null" }
    .take(10).joinToString("\n").take(2600)

internal fun apkSize(bytes:Long):String = if (bytes < 1_000_000) "${(bytes+999)/1000} КБ"
    else String.format(Locale.forLanguageTag("ru"),"%.1f МБ",bytes/1_000_000.0)

private val releaseLock = Mutex()
private var cachedRelease: Triple<String,Long,ReleaseResult>? = null

// Reuse a recent automatic check, including the validated asset, when the page opens.
private suspend fun Context.checkGitHub(repo:String,force:Boolean = false): ReleaseResult = releaseLock.withLock {
    val now = System.currentTimeMillis()
    cachedRelease?.let { (name,time,value) ->
        if (repo == name && now-time in 0L until (if (force) 1500L else 900_000L)) return@withLock value
    }
    val response = withContext(Dispatchers.IO) {
        runCatching { fetchRelease(repo) }.getOrDefault(ReleaseResult.Failed)
    }
    if (response is ReleaseResult.Stable || response == ReleaseResult.Missing) {
        val checked = System.currentTimeMillis()
        cachedRelease = Triple(repo,checked,response)
        schedulePrefs.edit().putLong("releaseSuccess:$repo",checked)
            .putString("releaseTag:$repo",(response as? ReleaseResult.Stable)?.tag).apply()
    } else cachedRelease = null
    response
}

@Composable
internal fun UpdatesScreen(online: Boolean, close: () -> Unit) {
    val context = LocalContext.current
    val prefs = context.schedulePrefs
    val scope = rememberCoroutineScope()
    val repo = BuildConfig.RELEASES_REPO
    val installed = BuildConfig.VERSION_NAME
    var checking by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ReleaseResult?>(null) }
    var checked by remember { mutableLongStateOf(prefs.getLong("releaseSuccess:$repo",0)) }
    var progress by remember { mutableFloatStateOf(0f) }
    var download by remember { mutableStateOf<Job?>(null) }
    var ready by remember { mutableStateOf<File?>(null) }
    var notice by remember { mutableStateOf("") }
    var confirmClose by remember { mutableStateOf(false) }
    fun leave() { if (download != null) confirmClose = true else close() }
    BackHandler { leave() }
    if (confirmClose && download != null) {
        AlertDialog(onDismissRequest = { confirmClose = false },title = { Text("Остановить загрузку?") },
            text = { Text("При следующей попытке файл загрузится заново.") },
            confirmButton = { TextButton({ download?.cancel(); close() }) { Text("Остановить") } },
            dismissButton = { TextButton({ confirmClose = false }) { Text("Продолжить") } })
    }
    suspend fun check(force:Boolean) {
        if (checking || download != null || ready != null) return
        checking = true
        notice = ""
        try {
            result = context.checkGitHub(repo,force)
            checked = prefs.getLong("releaseSuccess:$repo",0)
        } finally { checking = false }
    }
    LaunchedEffect(online) { if (online && result !is ReleaseResult.Stable) check(false) }
    fun open(suffix: String) {
        val uri = Uri.parse("https://github.com/$repo$suffix")
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            .onFailure { android.widget.Toast.makeText(context,"Не удалось открыть GitHub",android.widget.Toast.LENGTH_SHORT).show() }
    }
    val latest = result as? ReleaseResult.Stable
    val available = latest?.tag?.takeIf { newerRelease(it, installed) }
    val asset = latest?.apk
    val file = ready
    val busy = download != null
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val status = when {
        file != null -> "Можно установить"
        busy -> if (progress >= 1f) "Проверяем APK…" else "Загрузка · ${(progress*100).toInt()}%"
        checking -> "Проверяем версию…"
        !online -> "Нет подключения"
        available != null -> "Доступна версия ${available.trimStart('v','V')}"
        result == ReleaseResult.Missing -> "Пока нет релизов"
        result == ReleaseResult.Limited -> "Лимит запросов GitHub"
        result == ReleaseResult.Unsupported -> "Неизвестный формат версии"
        result == ReleaseResult.Failed -> "Проверка не удалась"
        latest != null && newerRelease(installed,latest.tag) -> "Установлена более новая сборка"
        latest != null -> "Обновлений нет"
        else -> "Проверка обновлений"
    }
    val hint = when {
        file != null -> "Подпись и контрольная сумма проверены. Если Android запросит разрешение, вернитесь и нажмите «Установить» ещё раз."
        busy -> "При получении файла проверим его размер, контрольную сумму и подпись."
        checking -> "Получаем последний стабильный релиз с GitHub."
        !online -> "Подключитесь к интернету для проверки." + (prefs.getString("releaseTag:$repo",null)?.let { " Последний известный релиз · $it" } ?: "")
        result == ReleaseResult.Limited -> "Попробуйте позже или откройте релизы в браузере."
        result == ReleaseResult.Failed -> "Не удалось связаться с GitHub. Повторите попытку."
        result == ReleaseResult.Unsupported -> "Проверьте список релизов на GitHub."
        available != null && asset == null -> "Нет подходящего APK с контрольной суммой. Проверьте файлы релиза."
        available != null -> "Установку вы подтвердите в Android."
        latest != null && newerRelease(installed,latest.tag) -> "Последний стабильный релиз · ${latest.tag}"
        else -> "Приложение автоматически проверяет обновления раз в сутки."
    }
    Surface(Modifier.fillMaxSize().semantics { paneTitle = "Обновления" }) {
        Box(Modifier.fillMaxSize(),contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = 720.dp).fillMaxSize().screenEntrance(Unit)) {
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = ::leave) { Glyph("Назад",-1) }
                    Text("Обновления",Modifier.padding(start = 8.dp).semantics { heading() },
                        style = type.headlineSmall,fontWeight = FontWeight.SemiBold)
                }
                Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(shape = MaterialTheme.shapes.extraLarge,color = colors.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(20.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Image(painterResource(R.drawable.kbp_mark),null,
                                    Modifier.size(56.dp).background(androidx.compose.ui.graphics.Color(0xff113f40),CircleShape))
                                Column {
                                    Text("Пары КБП",style = type.titleMedium)
                                    Text("Установлена версия $installed",style = type.bodyMedium,color = colors.onSurfaceVariant)
                                }
                            }
                            Text(status,Modifier.semantics { liveRegion = LiveRegionMode.Polite },style = type.headlineSmall,
                                fontWeight = FontWeight.SemiBold,color = colors.primary)
                            Text(hint,style = type.bodyMedium,color = colors.onSurfaceVariant)
                            if (checking || busy && progress >= 1f) LinearProgressIndicator(Modifier.fillMaxWidth())
                            else if (busy) LinearProgressIndicator(progress = { progress },modifier = Modifier.fillMaxWidth())
                            if (notice.isNotBlank()) Text(notice,color = colors.error)
                            val button = Modifier.fillMaxWidth().heightIn(min = 50.dp)
                            when {
                                busy -> OutlinedButton({ download?.cancel() },button) { Text("Отменить загрузку") }
                                file != null -> Button({
                                    runCatching { context.installUpdate(file) }
                                        .onFailure { notice = "Не удалось открыть установщик. Проверьте релиз на GitHub." }
                                },button) { Text("Установить") }
                                available != null && asset != null -> Button({
                                    progress = 0f
                                    notice = ""
                                    download = scope.launch {
                                        try {
                                            ready = context.downloadUpdate(asset, available) { progress = it }
                                        } catch (e: CancellationException) {
                                            throw e
                                        } catch (_: Exception) {
                                            notice = "Не удалось скачать или проверить APK. Установка остановлена."
                                        } finally { download = null; confirmClose = false }
                                    }
                                },button,enabled = online && !checking) { Text("Скачать · " + apkSize(asset.size)) }
                                available != null -> Button({ open("/releases/tag/$available") },button) { Text("Открыть релиз") }
                                else -> Button({ scope.launch { check(true) } },button,enabled = online && !checking) {
                                    Text(if (result == ReleaseResult.Failed) "Повторить проверку" else "Проверить обновления")
                                }
                            }
                            if (checked > 0) Text("Последняя проверка · " + Instant.ofEpochMilli(checked).atZone(zone)
                                .format(DateTimeFormatter.ofPattern("dd.MM.yyyy, HH:mm")),style = type.labelMedium,color = colors.onSurfaceVariant)
                        }
                    }
                    if (latest != null && latest.notes.isNotBlank()) {
                        var expanded by rememberSaveable(latest.tag) { mutableStateOf(available != null) }
                        Surface(onClick = { expanded = !expanded },shape = MaterialTheme.shapes.large,color = colors.surfaceContainer) {
                            Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text("Что нового в ${latest.tag.trimStart('v','V')}",Modifier.weight(1f),style = type.titleMedium)
                                    Glyph(if (expanded) "Свернуть" else "Развернуть",if (expanded) 5 else 0)
                                }
                                if (expanded) for (line in latest.notes.lines()) Text(line,style = type.bodyMedium)
                            }
                        }
                    }
                    if (available != null && !busy && file == null) {
                        var options by remember { mutableStateOf(false) }
                        TextButton({ options = true }) { Text("Напомнить позже или пропустить") }
                        if (options) SettingsSheet("Напоминания", { options = false },dismissIcon = true) {
                            TextButton({
                                prefs.edit().remove("skip:$repo").putString("later:$repo",available)
                                    .putLong("until:$repo",System.currentTimeMillis()+86_400_000L).apply()
                                close()
                            }) { Text("Напомнить через сутки") }
                            TextButton({
                                prefs.edit().putString("skip:$repo",available).remove("until:$repo").apply()
                                close()
                            }) { Text("Пропустить $available") }
                        }
                    }
                    Text("GitHub",Modifier.padding(start = 12.dp),style = type.titleSmall,color = colors.primary)
                    Surface(shape = MaterialTheme.shapes.extraLarge,color = colors.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp,vertical = 6.dp)) {
                            Option("Все релизы") { open("/releases") }
                            Option("Репозиторий",repo) { open("") }
                            Option("Сообщить о проблеме") { open("/issues") }
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }
            }
        }
    }
}
