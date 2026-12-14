package by.kbp.schedule

import android.net.Uri
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.draw.alpha
import android.net.ConnectivityManager
import android.net.Network
import androidx.compose.foundation.pager.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.drop
import androidx.compose.ui.platform.LocalConfiguration
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.graphics.graphicsLayer
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Build
import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.*
import java.time.*
import java.time.format.DateTimeFormatter

internal const val HOME = "https://kbp.by/rasp/timetable/view_beta_kbp/"
internal fun allowed(url: String) = url.startsWith(HOME)
internal fun validWeeks(data: JSONArray): Boolean = runCatching {
    data.length() in 1..8 && (0 until data.length()).all { w ->
        val week = data.getJSONObject(w)
        val days = week.getJSONArray("days")
        val original = week.optJSONArray("original")
        days.length() == 6 && (0..5).all { d ->
            val day = days.getJSONObject(d)
            day.getString("name").isNotBlank() &&
                listOfNotNull(day.getJSONArray("lessons"), original?.getJSONArray(d)).all { lessons ->
                    (0 until lessons.length()).all { i ->
                        val lesson = lessons.getJSONObject(i)
                        lesson.getString("subject").pairWording().isNotBlank() && (lesson.getString("number").toIntOrNull() ?: 0) > 0
                    }
                }
        }
    }
}.getOrDefault(false)

internal val zone = ZoneId.of("Europe/Minsk")

class MainActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { schedulePrefs }
            var theme by remember { mutableStateOf(prefs.getString("theme","system")!!) }
            val dark = when (theme) {
                "light" -> false
                "dark" -> true
                else -> isSystemInDarkTheme()
            }
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            var dynamic by remember { mutableStateOf(prefs.getBoolean("dynamicColors", prefs.getBoolean("introduced", false))) }
            val colors = remember(dark, dynamic) { scheduleColors(dark, dynamic) }
            var lite by remember { mutableStateOf(lightweight()) }
            DisposableEffect(Unit) {
                val listener = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) lite = lightweight()
                }
                lifecycle.addObserver(listener)
                onDispose { lifecycle.removeObserver(listener) }
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    val cutoff = System.currentTimeMillis() - 86_400_000L
                    for (folder in listOf("updates", "shared-schedules")) {
                        java.io.File(cacheDir, folder).listFiles()?.filter { it.isFile && it.lastModified() < cutoff }
                            ?.forEach { it.delete() }
                    }
                }
            }
            CompositionLocalProvider(LocalLite provides lite) {
                MaterialTheme(colorScheme = paletteTransition(colors)) {
                    var welcome by rememberSaveable { mutableStateOf(!prefs.getBoolean("introduced", false)) }
                    var whatsNew by rememberSaveable {
                        mutableStateOf(!welcome && prefs.getInt("seenVersion", 1) < BuildConfig.VERSION_CODE)
                    }
                    if (whatsNew) WhatsNew {
                        prefs.edit().putInt("seenVersion", BuildConfig.VERSION_CODE).apply()
                        whatsNew = false
                    }
                    var help by rememberSaveable { mutableStateOf(false) }
                    Surface(Modifier.fillMaxSize()) {
                        val choosePalette: (Boolean) -> Unit = { enabled ->
                            dynamic = enabled
                            prefs.edit().putBoolean("dynamicColors", enabled).apply()
                            refreshWidgets()
                        }
                        if (!welcome) Schedule(theme, dynamic, choosePalette, { choice ->
                            theme = choice
                            prefs.edit().putString("theme", choice).apply()
                            refreshWidgets()
                        }) { help = true }
                        if (welcome || help) Introduction(help, prefs.contains("selected"), dynamic, choosePalette) {
                            prefs.edit().putInt("seenVersion", BuildConfig.VERSION_CODE).putBoolean("introduced", true).putBoolean("dynamicColors", dynamic).apply()
                            welcome = false
                            help = false
                        }
                    }
                }
            }
        }
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Schedule(theme: String, dynamic: Boolean, onDynamic: (Boolean) -> Unit, onTheme: (String) -> Unit, onHelp: () -> Unit) {
        val prefs = remember { getSharedPreferences("schedule", MODE_PRIVATE) }
        var groups by remember {
            val stored = runCatching { JSONObject(prefs.getString("groups",null)!!) }.getOrNull()
            mutableStateOf(stored?.takeIf { it.length() > 0 && it.keys().asSequence().all { k -> allowed(it.optString(k)) } }
                ?: JSONObject(assets.open("groups.json").bufferedReader().use { it.readText() }))
        }
        var homeGroup by remember { mutableStateOf(prefs.getString("selected","").orEmpty()) }
        var group by rememberSaveable {
            val fromAlert = intent.getStringExtra("openGroup")?.takeIf { groups.has(it) }
            mutableStateOf(fromAlert ?: homeGroup)
        }
        var alertDialog by rememberSaveable { mutableStateOf(false) }
        var requestedGroup by rememberSaveable { mutableStateOf("") }
        var query by rememberSaveable { mutableStateOf("") }
        var choosing by rememberSaveable { mutableStateOf(!groups.has(group)) }
        val pickerGrid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
        var pickerLetter by rememberSaveable { mutableStateOf("") }
        var pickerHasParent by rememberSaveable { mutableStateOf(false) }
        var returnToPicker by rememberSaveable { mutableStateOf(false) }
        var previousWeeks by remember { mutableStateOf<JSONArray?>(null) }
        var previousStamp by remember { mutableStateOf<String?>(null) }
        var reload by remember { mutableIntStateOf(0) }
        val url = if (choosing) HOME + "?q=" else groups.optString(group)
        var subscriptions by remember { mutableStateOf(prefs.subscriptions(groups)) }
        var active by remember { mutableStateOf(alertsAllowed()) }
        val alertGroup = if (choosing) subscriptions.keys.firstOrNull() ?: homeGroup.ifBlank { group } else group
        val alertUrl = groups.optString(alertGroup)
        val watching = subscriptions.containsKey(alertGroup)
        val alertStatus = when {
            subscriptions.isEmpty() -> "Уведомления выключены"
            !active -> "Уведомления заблокированы в Android"
            else -> "Подписки · " + subscriptions.keys.joinToString()
        }
        LaunchedEffect(Unit) {
            if (subscriptions.isNotEmpty() && !prefs.contains("watchGroup")) saveSubscriptions(subscriptions)
        }
        DisposableEffect(Unit) {
            val listener = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) active = alertsAllowed()
            }
            lifecycle.addObserver(listener)
            onDispose { lifecycle.removeObserver(listener) }
        }
        fun configure(enable: Boolean) {
            setAlerts(enable,alertUrl,alertGroup)
            subscriptions = prefs.subscriptions(groups)
            active = alertsAllowed()
        }
        val tick = selectionTick()
        fun toggleHome() {
            tick()
            homeGroup = if (homeGroup == group) "" else group
            prefs.edit().putString("selected", homeGroup.takeIf { it.isNotBlank() }).apply()
            refreshWidgets()
        }
        fun selectGroup(name: String) {
            previousWeeks = null
            returnToPicker = true
            group = name
            choosing = false
        }
        val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted && requestedGroup == alertGroup) {
                runCatching { configure(true) }.onSuccess { alertDialog = false }
            }
        }
        var testing by rememberSaveable { mutableStateOf(false) }
        if (testing && groups.has(alertGroup)) {
            NotificationPreview(alertGroup) { testing = false }
        } else if (alertDialog && groups.has(alertGroup)) {
            var problem by remember { mutableStateOf(false) }
            val dismiss = {
                alertDialog = false
            }
            AlertDialog(onDismissRequest = dismiss,
                title = { Text("Уведомления · $alertGroup", Modifier.combinedClickable(
                    onLongClick = { testing = true }, onClick = {}
                )) },
                text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(alertStatus, color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.titleMedium)
                    for (name in subscriptions.keys.filter { it != alertGroup }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(name, Modifier.weight(1f))
                            TextButton(onClick = {
                                setAlerts(false,subscriptions.getValue(name),name)
                                subscriptions = prefs.subscriptions(groups)
                            }) { Text("Отключить") }
                        }
                    }
                    AlertFilters(alertGroup)
                    Text("Расход заряда", Modifier.padding(top = 18.dp), fontWeight = FontWeight.SemiBold)
                    Text("Приложение не работает постоянно. Проверяем чаще утром и вечером, реже ночью и при экономии заряда. Точное время выбирает Android.",
                        Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodyMedium)
                    if (!active && (watching || Build.VERSION.SDK_INT < 33 || prefs.contains("permissionAsked"))) TextButton(onClick = {
                        startActivity(android.content.Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,packageName))
                    }) { Text("Разрешить в настройках Android") }
                    if (problem) Text("Не удалось запланировать проверку.",color = MaterialTheme.colorScheme.error)
                } },
                confirmButton = { TextButton(onClick = {
                    if (!watching && !active && Build.VERSION.SDK_INT >= 33) {
                        requestedGroup = alertGroup
                        prefs.edit().putBoolean("permissionAsked",true).apply()
                        notifications.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching { configure(!watching) }.onSuccess { dismiss() }.onFailure { problem = true }
                    }
                }) { Text(if (watching) "Отключить $alertGroup" else "Включить для $alertGroup") } },
                dismissButton = { TextButton(onClick = dismiss) { Text("Закрыть") } })
        }
        var directoryNotice by rememberSaveable { mutableStateOf("") }
        fun applyDirectory() {
            val next = JSONObject(prefs.getString("groups","{}")!!)
            val lost = (listOf(homeGroup,group) + subscriptions.keys).filter {
                it.isNotEmpty() && !next.has(it)
            }.distinct()
            if (lost.isNotEmpty()) {
                directoryNotice = "В списке КБП больше нет ${lost.joinToString()}. Выберите новую группу." +
                    if (lost.any { it in subscriptions }) " Подписки на исчезнувшие группы отключены." else ""
                alertDialog = false
                testing = false
            }
            if (!next.has(group)) {
                group = ""
                choosing = true
            }
            homeGroup = prefs.getString("selected", null).orEmpty()
            subscriptions = prefs.subscriptions(next)
            groups = next
            refreshWidgets()
        }
        val cache = if (choosing) "groups" else url
        val initial = remember(cache) {
            val saved = if (choosing) null else listOf(url, "backup:$url").firstNotNullOfOrNull { key ->
                val json = prefs.getString(key, null) ?: return@firstNotNullOfOrNull null
                val data = ScheduleSnapshot.read(json)
                    ?: return@firstNotNullOfOrNull null
                val stamp = if (key == url) "time:$url" else "backupTime:$url"
                data to prefs.getString(stamp, null)
            }
            saved ?: run {
                val snapshot = if (!choosing && group == "Л-591" && Uri.parse(url).getQueryParameter("id") == "28")
                    assets.open("sample28.json").bufferedReader().use { JSONArray(it.readText()) }
                else JSONArray()
                snapshot to if (choosing) prefs.getString("time:$cache", null) else null
            }
        }
        var weeks by remember(cache) { mutableStateOf(initial.first) }
        var updated by remember(cache) { mutableStateOf(initial.second) }
        var primaryChecked by remember(cache) { mutableLongStateOf(prefs.getLong("lastOnline:$url",0L)) }
        var visibleJson by remember(cache) { mutableStateOf(prefs.getString(cache,null)) }
        DisposableEffect(cache) {
            val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { store, key ->
                if (!choosing && key == "revision:$cache") {
                    val json = store.getString(cache,null)
                    if (json != null && json != visibleJson) {
                        val latest = ScheduleSnapshot.read(json)
                        if (latest != null) {
                            weeks = latest
                            visibleJson = json
                        }
                    }
                    primaryChecked = store.getLong("lastOnline:$url",0L)
                    updated = store.getString("time:$cache",null)
                }
            }
            prefs.registerOnSharedPreferenceChangeListener(listener)
            onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
        }
        LaunchedEffect(choosing, group) { if (!choosing) prefs.noteGroup(group) }
        var today by remember { mutableStateOf(LocalDate.now(zone)) }
        val openedOn = rememberSaveable { today.toEpochDay() }
        DisposableEffect(Unit) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) today = LocalDate.now(zone)
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(today) {
            delay((today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() -
                System.currentTimeMillis()).coerceAtLeast(500L))
            today = LocalDate.now(zone)
        }
        var mode by remember { mutableStateOf(prefs.scheduleSource()) }
        var manualRefresh by remember(cache) { mutableStateOf(false) }
        var loading by remember(cache,reload) {
            val last = System.currentTimeMillis() - prefs.getLong("lastOnline:$url",0L)
            mutableStateOf(manualRefresh || if (!choosing) weeks.length() == 0 || last !in 0L until 120_000L
                else prefs.directoryDue())
        }
        var pulled by remember(cache) { mutableStateOf(false) }
        LaunchedEffect(loading, reload) {
            if (!loading) {
                pulled = false
                manualRefresh = false
            }
        }
        var failed by remember(cache,reload) { mutableStateOf(false) }
        var file by remember(cache) { mutableStateOf<Uri?>(null) }
        var error by remember(cache,reload) { mutableStateOf("Не удалось обновить данные с kbp.by.") }
        val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                file = uri
                manualRefresh = true
                reload++
            }
        }
        val source = file
        val imported = source != null
        val pinned = mode == ScheduleSource.RASP && !choosing && !imported
        val connectivity = remember { getSystemService(ConnectivityManager::class.java) }
        var online by remember { mutableStateOf(connectivity.activeNetwork != null) }
        DisposableEffect(connectivity) {
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) { online = true }
                override fun onLost(network: Network) { online = connectivity.activeNetwork != null }
            }
            val registered = runCatching {
                connectivity.registerDefaultNetworkCallback(callback, Handler(Looper.getMainLooper()))
            }.isSuccess
            onDispose { if (registered) connectivity.unregisterNetworkCallback(callback) }
        }
        var offline by remember(cache) { mutableStateOf(false) }
        LaunchedEffect(online,cache,reload) {
            if (!online && !imported) {
                offline = true
                loading = false
                failed = true
                error = "Без сети. Обновим данные при подключении."
            } else if (online && offline) {
                offline = false
                if (!imported) { manualRefresh = true; reload++ }
            }
        }
        var lastDay by remember { mutableStateOf(today) }
        LaunchedEffect(today) {
            if (today != lastDay) {
                lastDay = today
                refreshWidgets()
                if (online && !imported && !loading) { manualRefresh = true; reload++ }
            }
        }
        // Returning to a long-lived activity must also revalidate the cached schedule.
        val busy by rememberUpdatedState(loading)
        DisposableEffect(cache,online,imported,pinned) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME && online && !imported && !busy) {
                    val age = System.currentTimeMillis() - prefs.getLong(if (pinned) "lastOnline:rasp:$group" else "attempt:$url",0L)
                    if (prefs.directoryDue() || (!choosing && age !in 0L until 15 * 60_000L)) reload++
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer) }
        }
        // Draw the cached content before starting the browser.
        var ready by remember(cache) { mutableStateOf(false) }
        LaunchedEffect(cache) {
            withFrameNanos { }
            delay(220)
            ready = true
        }
        // Check the directory after the timetable, even when startup bypasses the picker.
        if (ready && online && !choosing && !loading && !imported) {
            DisposableEffect(cache, reload, today) {
                val view = if (prefs.directoryDue()) runCatching { WebView(this@MainActivity) }.getOrNull() else null
                var finished = false
                val refresh = view?.let { browser ->
                    OnlineRefresh(browser, HOME + "?q=", null) { problem ->
                        finished = true
                        prefs.edit().putLong("groupsAttempt", System.currentTimeMillis()).apply()
                        if (problem == null) applyDirectory()
                        browser.destroy()
                    }.also { it.start() }
                }
                onDispose {
                    if (!finished) {
                        refresh?.cancel()
                        view?.destroy()
                    }
                }
            }
        }
        if (!pinned && ready && loading && (online || imported)) key(cache,reload) {

            val browser = remember {
                runCatching {
                    WebView(this).apply {
                        settings.javaScriptEnabled = true
                        settings.blockNetworkLoads = imported
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                        isFocusable = false
                        if (imported) webViewClient = object : WebViewClient() {
                            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                                error = "Не удалось открыть файл в Android WebView."
                                failed = true
                                loading = false
                                return true
                            }
                        }
                    }
                }.getOrNull()
            }
            if (browser == null) {
                LaunchedEffect(Unit) {
                    error = "Для загрузки нужен Android System WebView. Проверьте, включён ли он."
                    failed = true
                    loading = false
                }
            } else {
                // Online parsing only needs the DOM, just like ScheduleJob.
                if (!imported) {
                    DisposableEffect(browser) {
                        if (!choosing) prefs.edit().putLong("attempt:$url", System.currentTimeMillis()).apply()
                        val refresh = OnlineRefresh(browser,url,if (choosing) null else group) { message ->
                            if (choosing) prefs.edit().putLong("groupsAttempt", System.currentTimeMillis()).apply()
                            if (message != null) {
                                error = message
                                failed = true
                            } else if (choosing) {
                                applyDirectory()
                            }
                            loading = false
                        }
                        refresh.start()
                        onDispose {
                            refresh.cancel()
                            browser.destroy()
                        }
                    }
                } else {
                    AndroidView(factory = { browser }, modifier = Modifier.size(1.dp))
                    DisposableEffect(browser) {
                        onDispose { browser.destroy() }
                    }
                    LaunchedEffect(browser) {
                        val html = withContext(Dispatchers.IO) {
                            runCatching {
                                contentResolver.openInputStream(source)?.bufferedReader()?.use { reader ->
                                    val buf = CharArray(512 * 1024)
                                    var size = 0
                                    while (size < buf.size) {
                                        val n = reader.read(buf, size, buf.size - size)
                                        if (n <= 0) break
                                        size += n
                                    }
                                    require(size in 1 until buf.size)
                                    String(buf, 0, size)
                                }
                            }.getOrNull()
                        }
                        if (html == null) {
                            error = "Не удалось прочитать HTML. Выберите файл меньше 512 тыс. символов."
                            loading = false
                            failed = true
                            return@LaunchedEffect
                        }
                        // Parse as inert HTML. Never navigate to the file or execute its scripts.
                        val js = withContext(Dispatchers.IO) {
                            ScheduleScript.read(applicationContext) + "\nreadSchedule(new DOMParser().parseFromString(" +
                                JSONObject.quote(html) + ", 'text/html'))"
                        }
                        val job = coroutineContext[kotlinx.coroutines.Job]!!
                        browser.evaluateJavascript(js) { raw ->
                            if (!job.isActive || !loading) return@evaluateJavascript
                            val result = runCatching { JSONObject(raw) }.getOrNull()
                            val data = result?.optJSONArray("weeks")
                            val names = result?.optJSONArray("groupNames")
                            if (data == null || !validWeeks(data) || names == null ||
                                (0 until names.length()).none { names.optString(it).equals(group,true) }) {
                                error = "Не найдено расписание группы $group. Выберите HTML этой группы."
                                failed = true
                            } else {
                                val editor = prefs.edit()
                                if (weeks.length() > 0 && updated != null) {
                                    editor.putString("backup:$cache",weeks.toString())
                                    editor.putString("backupTime:$cache",updated)
                                }
                                weeks = data
                                updated = "из файла " + LocalDateTime.now(zone).format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm"))
                                editor.putString(cache,data.toString()).putString("time:$cache",updated)
                                    .remove("lastOnline:$cache").putLong("revision:$cache",System.nanoTime()).apply()
                                refreshWidgets()
                            }
                            loading = false
                        }
                        delay(30000)
                        if (loading) {
                            loading = false
                            failed = true
                            browser.stopLoading()
                        }
                    }
                }
            }
        }
        val directory = rememberRaspDirectory(online, today)
        WarmGroups(if (choosing) "" else group, listOf(homeGroup) + subscriptions.keys,directory,today,online && !imported)
        val detailsOnly = mode == ScheduleSource.DETAILS
        val alternative = rememberRasp(group, directory[group]?.id, today, online && !choosing && !imported, reload) { busy, problem ->
            if (pinned) {
                loading = busy
                failed = problem
                if (problem) error = "Не удалось обновить расписание с rasp.kbp.by."
            }
        }
        fun setSource(next: ScheduleSource) {
            mode = next
            prefs.saveSource(next)
            refreshWidgets()
            manualRefresh = true
            reload++
        }
        val bothAvailable = !choosing && !imported && alternative != null && weeks.length() > 0 && updated != null
        var recovering by remember(cache) { mutableStateOf(false) }
        var retries by remember(cache) { mutableIntStateOf(0) }
        LaunchedEffect(cache, failed, online, loading, imported) {
            if (!choosing && !imported && !loading) {
                recovering = failed
                if (!failed) retries = 0
                else if (online && retries < 3) {
                    delay(listOf(60_000L, 180_000L, 600_000L)[retries])
                    if (lifecycle.currentState == Lifecycle.State.RESUMED) {
                        retries++
                        manualRefresh = true
                        reload++
                    }
                }
            }
        }
        val fallback = !imported && (weeks.length() == 0 || updated == null ||
            ((failed || recovering) && (alternative?.timestamp ?: 0) > prefs.getLong("lastOnline:$url",0)))
        val useRasp = pinned || (mode == ScheduleSource.AUTO && alternative != null && !choosing && fallback)
        val emptyWeeks = remember { JSONArray() }
        val displayed = when {
            useRasp -> alternative?.weeks ?: emptyWeeks
            mode != ScheduleSource.AUTO && !imported && updated == null -> emptyWeeks
            else -> weeks
        }
        val displayedStamp = if (useRasp) alternative?.saved else updated
        fun openPicker() {
            pickerHasParent = displayed.length() > 0
            previousWeeks = displayed.takeIf { it.length() > 0 }
            previousStamp = displayedStamp
            choosing = true
        }
        if (directoryNotice.isNotEmpty()) {
            AlertDialog(onDismissRequest = { directoryNotice = "" },
                title = { Text("Список групп обновился") },
                text = { Text(directoryNotice) },
                confirmButton = { TextButton(onClick = { directoryNotice = ""; choosing = true }) { Text("К группам") } },
                dismissButton = { TextButton(onClick = { directoryNotice = "" }) { Text("Закрыть") } })
        }
        val releases = remember { SnackbarHostState() }
        var releasePanel by rememberSaveable { mutableStateOf(false) }
        ReleaseCheck(online, releases) { releasePanel = true }

        val feedback = remember(cache,reload) { SnackbarHostState() }
        fun refreshFromGesture() {
            if (loading) return
            tick()
            pulled = true
            file = null
            manualRefresh = true
            reload++
        }
        LaunchedEffect(feedback,failed,error) {
            if (failed && choosing) feedback.showSnackbar("Показан сохранённый список групп",
                actionLabel = "Обновить",duration = SnackbarDuration.Short).let {
                if (it == SnackbarResult.ActionPerformed) { manualRefresh = true; reload++ }
            }
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).windowInsetsPadding(WindowInsets.safeDrawing),contentAlignment = Alignment.TopCenter) {
            var settingsOpen by rememberSaveable(cache) { mutableStateOf(false) }
            var panel by rememberSaveable(cache) { mutableStateOf("") }
            var showTime by remember { mutableStateOf(prefs.getBoolean("showTime",true)) }
            var dense by remember { mutableStateOf(prefs.getBoolean("dense", false)) }
            var sharing by remember(cache) { mutableStateOf(false) }
            var menu by remember(cache) { mutableStateOf(false) }
            val canReturn = choosing && pickerHasParent && group.isNotEmpty() && groups.has(group)
            val shortcut = if (today.toEpochDay() == openedOn && (group == homeGroup || homeGroup.isBlank())) when(intent.action) {
                "by.kbp.schedule.TODAY" -> studyDate(today)
                "by.kbp.schedule.TOMORROW" -> studyDate(today.plusDays(1))
                else -> null
            } else null
            val openDate = shortcut ?: intent.getLongExtra("openDate", -1L).takeIf {
                it > 0 && today.toEpochDay() == openedOn && intent.getStringExtra("openGroup") == group
            }?.let { LocalDate.ofEpochDay(it) }
            val selection = rememberSelection(group, today)

            val goBack = {
                if (choosing) choosing = false else {
                    returnToPicker = false
                    pickerHasParent = false
                    choosing = true
                }
            }
            Box(if (settingsOpen) Modifier.clearAndSetSemantics {} else Modifier) {
            BackPreview(choosing,
                enabled = (canReturn || !choosing && (returnToPicker || displayed.length() == 0)) &&
                    !settingsOpen && !alertDialog && !testing && !menu && panel.isEmpty() && directoryNotice.isEmpty(),
                back = goBack,
                previous = {
                    Text(if (choosing) group else "Группы КБП", Modifier.padding(vertical = 14.dp),
                        style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    if (choosing) {
                        val saved = previousWeeks
                        if (saved != null) {
                            Freshness(previousStamp, true)
                            WeekView(saved, today, previousStamp, openDate, selection, false, {}, group, dense, false, preview = true) {}
                        }
                    } else {
                        GroupPicker(groups, homeGroup, query, {}, {}, pickerGrid, pickerLetter, {}, directory, today)
                    }
                }
            ) {
                when (panel) {
                    "source" -> SourceSettings(mode,::setSource) { panel = "" }
                    "diagnostics" -> Diagnostics { panel = "" }

                    "theme" -> ThemeDialog(theme, onTheme, dynamic, onDynamic) { panel = "" }
                    "history" -> HistoryDialog(group) { panel = "" }
                    "archive" -> ArchiveSheet(prefs.getString("archive:${mode.record(group)}",null)) { panel = "" }
                    "time" -> TimeSettings(homeGroup,showTime,{
                        showTime = it
                        prefs.edit().putBoolean("showTime",it).apply()
                        refreshWidgets()
                    }) { panel = "" }
                    "widget" -> WidgetDialog(homeGroup) { panel = "" }
                }
                val openFile = { picker.launch(arrayOf("text/html","application/xhtml+xml")) }
                val openSite = {
                    runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
                        .onFailure { error = "Не удалось открыть браузер."; failed = true }
                    Unit
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (choosing) {
                        if (canReturn) {
                            IconButton(onClick = { choosing = false }) { Glyph("Назад", -1) }
                        }
                        Text("Группы КБП", style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    } else {
                        Column(Modifier.weight(1f)) {
                            Row(Modifier.heightIn(min = 48.dp).clickable(onClickLabel = "Сменить группу") {
                                openPicker()
                            }, verticalAlignment = Alignment.CenterVertically) {
                                Text(group, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(6.dp))
                                Glyph("Сменить группу", 0)
                            }
                            if (useRasp) Text("rasp.kbp.by · " + displayedStamp.orEmpty(),
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            else Freshness(updated, weeks.length() > 0)
                        }
                    }
                    if (!choosing) {
                        val pinned = group == homeGroup
                        val label = if (pinned) "Убрать из «Моя группа»" else "Сделать моей группой"
                        IconToggleButton(checked = pinned, onCheckedChange = { toggleHome() }) {
                            PinIcon(pinned, label)
                        }
                    }
                    if (groups.has(alertGroup)) IconButton(onClick = { alertDialog = true }) {
                        AlertIcon(watching && active, alertStatus)
                    }
                    Box {
                        IconButton(onClick = { menu = true }) { Glyph("Действия", 2) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            DropdownMenuItem(text = { Text(if (loading) "Загрузка…" else "Обновить") },
                                enabled = !loading, onClick = { menu = false; tick(); manualRefresh = true; file = null; reload++ })
                            if (!choosing && displayed.length() > 0) {
                                DropdownMenuItem(text = { Text("Поделиться картинкой") }, enabled = !sharing,
                                    onClick = { menu = false; sharing = true })
                            }
                            if (!choosing) DropdownMenuItem(text = { Text("История изменений") },
                                onClick = { menu = false; panel = "history" })
                            if (!choosing) DropdownMenuItem(text = { Text("Архив недель") },
                                onClick = { menu = false; panel = "archive" })
                            HorizontalDivider()
                            DropdownMenuItem(text = { Text("Настройки") },
                                onClick = { menu = false; settingsOpen = true })
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().height(8.dp)) {
                    if (loading && !pulled && (choosing || displayed.length() > 0)) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp))
                }
                if (failed && !choosing && displayed.length() > 0) {
                    Text(if (useRasp && !pinned) "Основной источник недоступен. Показано резервное расписание." else error, Modifier.padding(bottom = 8.dp), style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error)
                }
                if (choosing) {
                    PullToRefreshBox(pulled && loading, ::refreshFromGesture, Modifier.fillMaxSize()) {
                        Column(Modifier.fillMaxSize()) {
                            GroupPicker(groups, homeGroup, query, { query = it }, ::selectGroup,
                                pickerGrid, pickerLetter, { pickerLetter = it }, directory, today)
                        }
                    }
                } else {
                    if (displayed.length() == 0) {
                        val cancel = { openPicker() }
                        if (loading) {
                            key(cache,reload) { ScheduleLoading(imported, cancel) }
                        } else if (pinned) {
                            Column(Modifier.fillMaxWidth().padding(24.dp),horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("Нет расписания для $group с rasp.kbp.by",style = MaterialTheme.typography.titleLarge)
                                Text(if (online) "Попробуйте обновить данные или выберите другой источник." else "Нет сети и сохранённой копии.")
                                Button(onClick = ::refreshFromGesture, enabled = online) { Text("Обновить") }
                                TextButton(onClick = { panel = "source" }) { Text("Выбрать источник") }
                            }
                        } else {
                            NoSchedule(!online, imported, error, { file = null; manualRefresh = true; reload++ }, openFile, openSite)
                        }
                    } else key(group) {
                        WeekView(displayed, today, displayedStamp, openDate, selection, pulled && loading, ::refreshFromGesture,
                            group, dense, sharing, supplement = if (imported) null else alternative, secondary = useRasp, showTime = showTime,
                            primary = if (bothAvailable && mode == ScheduleSource.AUTO && !loading && !failed && online &&
                                comparableChecks(primaryChecked,alternative?.timestamp ?: 0L,System.currentTimeMillis())) weeks else null, detailsOnly = detailsOnly,
                            officialNames = mode == ScheduleSource.KBP, enableDetails = { panel = "source" }) { sharing = false }
                    }
                }
            }
            }
            if (settingsOpen) {
                androidx.activity.compose.BackHandler(panel.isEmpty() && !alertDialog && !testing) { settingsOpen = false }
                SettingsScreen(theme,dynamic,dense,showTime,homeGroup,alertGroup.takeIf { groups.has(it) },
                    alertStatus,group.takeUnless { choosing },
                    mode.label,
                    compact = { dense = it; prefs.edit().putBoolean("dense",it).apply() },
                    open = { item ->
                        when (item) {
                            "alerts" -> alertDialog = true
                            "help" -> onHelp()
                            "file" -> { settingsOpen = false; picker.launch(arrayOf("text/html","application/xhtml+xml")) }
                            "site" -> runCatching { startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))) }
                                .onFailure { android.widget.Toast.makeText(this@MainActivity,"Не удалось открыть браузер",android.widget.Toast.LENGTH_SHORT).show() }
                            else -> panel = item
                        }
                    },close = { settingsOpen = false })
            }
            if (releasePanel || panel == "github") {
                UpdatesScreen(online) {
                    releasePanel = false
                    if (panel == "github") panel = ""
                }
            } else {
                if (choosing && !settingsOpen) SnackbarHost(feedback, Modifier.align(Alignment.BottomCenter))
                SnackbarHost(releases, Modifier.align(Alignment.TopCenter))
            }
        }
    }
}

// A predictive preview can enter and leave composition without changing the selection.
private class WeekSelection(
    val title: MutableState<String?>,
    val day: MutableIntState,
    val changes: MutableState<Boolean>
)

@Composable
private fun rememberSelection(group: String, today: LocalDate): WeekSelection {
    val title = rememberSaveable(group, today) { mutableStateOf<String?>(null) }
    val day = rememberSaveable(group, today) { mutableIntStateOf(-1) }
    val changes = rememberSaveable(group) { mutableStateOf(true) }
    return remember(title, day, changes) { WeekSelection(title, day, changes) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ColumnScope.WeekView(weeks: JSONArray, today: LocalDate, updated: String?, openDate: LocalDate?,
                                 selection: WeekSelection, refreshing: Boolean, refresh: () -> Unit, group: String,
                                 dense: Boolean, sharing: Boolean, preview: Boolean = false,
                                 supplement: RaspData? = null, secondary: Boolean = false, showTime: Boolean = true,
                                 primary:JSONArray? = null, detailsOnly:Boolean = false, officialNames:Boolean = false,
                                 enableDetails:()->Unit = {}, shared: () -> Unit) {
    if (weeks.length() == 0) return
    val target = studyDate(today)
    val starts = remember(weeks, updated) {
        val anchor = if (updated == null) LocalDate.of(2026,12,14) else runCatching {
            LocalDate.parse(updated.takeLast(16).take(10),DateTimeFormatter.ofPattern("dd.MM.yyyy"))
        }.getOrDefault(today)
        List(weeks.length()) { weekStart(weeks.getJSONObject(it).optString("title"),anchor) }
    }
    val preferred = preferredWeek(starts,target)
    val settings = androidx.compose.ui.platform.LocalContext.current.schedulePrefs
    val page = remember(weeks) { SchedulePages(weeks) }
    val subjects = remember(supplement,detailsOnly) { if (detailsOnly) supplement?.subjectNames() else null }
    val followDay = settings.getBoolean("nextDay",false)
    val autoMinute = minuteNow(followDay && !preview && openDate == null)
    val autoDate = remember(page, supplement, today, preferred, openDate, autoMinute) {
        if (openDate != null || preferred < 0 || target != today || autoMinute == null || selection.day.value >= 0 || selection.title.value != null) null
        else {
            val d = today.dayOfWeek.value - 1
            val numbers = page.rows(preferred,d,true).filterNot { it.entry.subject.cancelled() }.map { it.number }
            val bells = supplement?.times(starts[preferred],d).bells()
            val line = Timeline(numbers,bells,null)
            val now = autoMinute
            studyDate(today.plusDays(1)).takeIf { line.complete && now >= line.schedule.last().end && preferredWeek(starts,it) >= 0 }
        }
    }
    val requestedDate = openDate ?: autoDate
    val requested = requestedDate?.let { preferredWeek(starts, it) } ?: -1
    var manualTitle by selection.title
    var day by selection.day
    val selectedDay = if (day >= 0) day else (if (requested >= 0 && manualTitle == null) requestedDate!! else target).dayOfWeek.value - 1
    val initialWeek = (0 until weeks.length()).firstOrNull {
        weeks.getJSONObject(it).optString("title") == manualTitle
    } ?: if (requested >= 0 && manualTitle == null) requested else preferred.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = initialWeek) { weeks.length() }
    val scope = rememberCoroutineScope()
    val tick = selectionTick()
    var showChanges by selection.changes
    val lite = LocalLite.current
    fun selectWeek(i: Int) {
        if (i in 0 until weeks.length()) scope.launch {
            if (lite) pager.scrollToPage(i) else pager.animateScrollToPage(i, animationSpec = ScheduleMotion.calendar())
        }
    }
    LaunchedEffect(weeks, today, requestedDate) {
        if (pager.settledPage != initialWeek) pager.scrollToPage(initialWeek)
        snapshotFlow { pager.settledPage }.drop(1).collect { settled ->
            if (settled in 0 until weeks.length()) {
                manualTitle = weeks.getJSONObject(settled).optString("title")
                tick()
            }
        }
    }
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val rowPadding = if (dense) 2.dp else if (LocalConfiguration.current.screenHeightDp <= 820) 5.dp else 10.dp
    val compact = LocalConfiguration.current.screenHeightDp < 510 || scale > 1.5f
    val weekdays = listOf("Понедельник","Вторник","Среда","Четверг","Пятница","Суббота","Воскресенье")

    val context = androidx.compose.ui.platform.LocalContext.current
    val prefs = context.schedulePrefs
    val record = prefs.scheduleSource().record(group)
    val unseen = if ((secondary && record == group) || preview) emptySet() else remember(weeks, record, selectedDay, pager.settledPage) {
        prefs.getStringSet("unread:$record", emptySet()).orEmpty()
    }
    LaunchedEffect(sharing) {
        if (sharing) {
            val current = pager.settledPage.coerceIn(0, weeks.length() - 1)
            val index = selectedDay.coerceIn(0, 5)
            val rows = page.rows(current, index, showChanges)
            val start = starts[current]
            val title = weeks.getJSONObject(current).optString("title")
            val date = start?.plusDays(index.toLong())
            val dayLabel = date?.format(DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", java.util.Locale.forLanguageTag("ru")))
                ?: "${weekdays[index]} · $title"
            val source = if (secondary) "rasp.kbp.by · $updated" else updated?.let { "Сохранено $it" } ?: "Архив за декабрь 2026"
            val mode = if (showChanges) "С учётом замен" else "Без замен"
            try {
                context.shareDay(group,dayLabel,"$mode · $source",rows)
            } catch (cancel: kotlinx.coroutines.CancellationException) {
                throw cancel
            } catch (_: Exception) {
                android.widget.Toast.makeText(context,"Не удалось создать или отправить изображение",android.widget.Toast.LENGTH_LONG).show()
            } finally { shared() }
        }
    }
    HorizontalPager(
        state = pager, modifier = Modifier.weight(1f).fillMaxWidth(), pageSpacing = 16.dp,
        flingBehavior = PagerDefaults.flingBehavior(pager, snapAnimationSpec = ScheduleMotion.calendar())
    ) { current ->
        Column(Modifier.fillMaxSize()) {
            val days = weeks.getJSONObject(current).getJSONArray("days")
            val index = selectedDay.coerceAtMost(days.length()-1)
            val changedDays = page.changes(current)
            val rows = page.rows(current, index, showChanges)
            val title = weeks.getJSONObject(current).optString("title").ifBlank { "Неделя ${current+1}" }
            val start = starts[current]
            val times = remember(supplement, start, index) { supplement?.times(start, index) }
            val date = start?.plusDays(index.toLong())
            val bells = remember(times,showTime) { if (showTime) times.bells() else emptyList() }
            val minute = minuteNow(date == today && bells.isNotEmpty() && !preview && (showChanges || !changedDays[index]))
            val line = remember(rows,bells,minute) {
                Timeline(rows.filterNot { it.entry.subject.cancelled() }.map { it.number },bells,minute)
            }
            LaunchedEffect(line.active?.number,line.next?.number,date) {
                if (minute != null && date == today && context.schedulePrefs.getString("selected",null) == group)
                    context.refreshWidgets()
            }
            var sheet by rememberSaveable(date?.toString()) { mutableStateOf(false) }
            if (sheet && pager.settledPage == current) {
                val stats = remember(page,current,supplement) { weekStats(page,current,start,supplement) }
                BellsSheet(date,bells,line,stats,showTime) { sheet = false }
            }
            val primaryRows = remember(primary,start,index,secondary,rows,showChanges,supplement) {
                if (primary == null || !showChanges || start == null) null
                else (0 until primary.length()).firstOrNull {
                    weekStart(primary.getJSONObject(it).optString("title"),today) == start
                }?.let { w ->
                    val day = primary.getJSONObject(w).getJSONArray("days").getJSONObject(index)
                    val other = supplement?.day(start.plusDays(index.toLong()))
                    if (!day.optBoolean("published") || other?.optBoolean("published") != true) null
                    else if (secondary) SchedulePages(primary).rows(w,index,true) else rows
                }
            }
            val mismatch = remember(primaryRows,date,supplement) {
                if (primaryRows == null || date == null || supplement == null) emptyList()
                else differencesForDay(primaryRows,supplement,date)
            }
            var compare by remember(date,current) { mutableStateOf(false) }
            if (compare && mismatch.isNotEmpty() && pager.settledPage == current)
                DifferenceSheet(date!!,mismatch,primaryRows!!,supplement!!,secondary,enableDetails) { compare = false }
            val pending = remember(unseen, start, index) {
                val prefix = "${start?.plusDays(index.toLong())}/"
                unseen.filter { it.startsWith(prefix) }.map { it.substringAfter('/') }.toSet()
            }
            if (!preview && showChanges && pending.isNotEmpty() && pager.settledPage == current) {
                LaunchedEffect(weeks, index, current) {
                    delay(2000)
                    if (context is ComponentActivity && context.lifecycle.currentState != Lifecycle.State.RESUMED) return@LaunchedEffect
                    val key = "unread:$record"
                    val left = prefs.getStringSet(key, emptySet()).orEmpty() -
                        pending.map { "${start?.plusDays(index.toLong())}/$it" }.toSet()
                    prefs.edit().putStringSet(key, left).apply()
                }
            }
            val calendar: @Composable () -> Unit = {
                    Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.primary) {
                        Column(Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp, bottom = 12.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { selectWeek(current - 1) }, enabled = current > 0) {
                                    Glyph("Предыдущая неделя", -1)
                                }
                                Box(Modifier.weight(1f).heightIn(min = 48.dp).clickable(
                                    enabled = preferred >= 0, onClickLabel = "Вернуться к текущей дате"
                                ) {
                                    if (current == preferred && index != target.dayOfWeek.value - 1) tick()
                                    manualTitle = weeks.getJSONObject(preferred).optString("title")
                                    day = target.dayOfWeek.value - 1
                                    selectWeek(preferred)
                                }, contentAlignment = Alignment.Center) {
                                    Text(title, style = type.titleMedium,
                                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                                }
                                IconButton(onClick = { selectWeek(current + 1) }, enabled = current < weeks.length()-1) {
                                    Glyph("Следующая неделя", 1)
                                }
                            }
                            BoxWithConstraints(Modifier.fillMaxWidth()) {
                                val cell = maxOf(48.dp * scale, maxWidth / days.length())
                                val scroll = rememberScrollState()
                                val sizePx = with(LocalDensity.current) { cell.roundToPx() }
                                val indicator = animateFloatAsState(index.toFloat(),
                                    animationSpec = ScheduleMotion.calendar(), label = "Выбранный день")
                                val overflow = 48.dp * scale * days.length() > maxWidth
                                if (overflow) LaunchedEffect(index, sizePx, scroll.viewportSize) {
                                    val left = index * sizePx
                                    val right = left + sizePx
                                    val destination = when {
                                        left < scroll.value -> left
                                        right > scroll.value + scroll.viewportSize -> right - scroll.viewportSize
                                        else -> return@LaunchedEffect
                                    }
                                    scroll.animateScrollTo(destination, ScheduleMotion.calendar())
                                }
                                // Do not consume week swipes when all dates fit, even if rounding adds a pixel.
                                Box(Modifier.horizontalScroll(scroll, enabled = overflow)) {
                                    // Only move the highlight layer. Calendar text and borders stay cached.
                                    Box(Modifier.matchParentSize()) {
                                        val shape = MaterialTheme.shapes.large
                                        Spacer(Modifier.width(cell).fillMaxHeight().graphicsLayer {
                                            translationX = indicator.value * sizePx
                                            if (!lite) {
                                                val stretch = kotlin.math.abs(indicator.value-index).coerceAtMost(1f)
                                                scaleX = 1f + .16f * stretch
                                                scaleY = 1f - .09f * stretch
                                            }
                                        }.padding(1.dp).background(colors.onPrimary.copy(alpha = .12f), shape)
                                            .border(1.5.dp, colors.onPrimary, shape))
                                    }
                                    Row {
                                        repeat(days.length()) { i ->
                                            val selected = index == i
                                            val date = start?.plusDays(i.toLong())
                                            val fresh = unseen.any { it.startsWith("$date/") }
                                            val label = listOfNotNull(weekdays[i], date?.format(dayFormat),
                                                if (date == today) "Сегодня" else null,
                                                if (fresh) "Новые изменения" else null,
                                                if (changedDays[i]) "Есть замены" else null).joinToString(", ")
                                            Box(Modifier.width(cell).heightIn(min = 48.dp)
                                                .selectable(selected, interactionSource = null, indication = null,
                                                    role = Role.Tab, onClick = { if (selectedDay != i) { tick(); manualTitle = title; day = i } })
                                                .semantics { contentDescription = label },
                                                contentAlignment = Alignment.Center) {
                                                Column(Modifier.clearAndSetSemantics {}.padding(top = 6.dp, bottom = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                                    verticalArrangement = Arrangement.Center) {
                                                    Text(days.getJSONObject(i).getString("name") + if (fresh) " •" else "",
                                                        style = type.labelMedium)
                                                    if (date != null) Text(date.dayOfMonth.toString(), style = type.titleLarge,
                                                        fontWeight = FontWeight.Medium)
                                                    Row(Modifier.height(6.dp),verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        if (date == today) Spacer(Modifier.size(4.dp).background(LocalContentColor.current,CircleShape))
                                                        if (changedDays[i]) Spacer(Modifier.size(14.dp,3.dp)
                                                            .background(LocalContentColor.current,CircleShape))
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
            }
            val dayHeader: @Composable () -> Unit = {

                val status = when {
                    !changedDays[index] && !days.getJSONObject(index).optBoolean("published",true) -> "Базовое расписание"
                    !changedDays[index] -> " · Замен нет"
                    !showChanges -> " · Без замен"
                    else -> ""
                }
                val heading: @Composable () -> Unit = {
                    Column(Modifier.clickable(onClickLabel = "Сводка недели и звонки") { sheet = true }) {
                        Text(weekdays[index], style = type.titleLarge, fontWeight = FontWeight.Bold)
                        Text(line.summary(date == today) + "  ›", style = type.bodyMedium,
                            color = if (showTime) colors.primary else colors.onSurfaceVariant)
                        if (status.isNotEmpty()) Text(status.removePrefix(" · "),style = type.labelMedium,color = colors.onSurfaceVariant)
                    }
                }
                val toggle: @Composable () -> Unit = {
                    Row(Modifier.heightIn(min = 48.dp).toggleable(showChanges, role = Role.Switch,
                        onValueChange = { tick(); showChanges = it }), verticalAlignment = Alignment.CenterVertically) {
                        Text("Замены", style = type.labelLarge)
                        Spacer(Modifier.width(8.dp))
                        Switch(checked = showChanges, onCheckedChange = null)
                    }
                }
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp,bottom = 6.dp)) {
                    if (maxWidth < 290.dp * scale) Column { heading(); toggle() }
                    else Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { heading() }
                        toggle()
                    }
                }
            }
            if (!compact) dayHeader()
            if (mismatch.isNotEmpty()) {
                Surface(onClick = { compare = true },shape = MaterialTheme.shapes.large,
                    color = colors.tertiaryContainer, modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                    Row(Modifier.padding(horizontal = 14.dp).heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically) {
                        Text("Расхождения · № " + mismatch.joinToString(),Modifier.weight(1f),style = type.labelLarge)
                        Text("Сравнить",style = type.labelLarge)
                        Glyph("",1,18)
                    }
                }
            }
            // A day has only a handful of pairs. Reuse row slots across dates.
            val listState = key(current, index) { rememberScrollState() }
            var top by remember(current,index) { mutableFloatStateOf(Float.NaN) }
            var focusY by remember(current,index) { mutableIntStateOf(-1) }
            var scrolled by remember(current,index) { mutableStateOf(false) }
            LaunchedEffect(focusY, top, listState.viewportSize) {
                if (!preview && !scrolled && focusY >= 0 && top.isFinite() && listState.viewportSize > 0) {
                    val offset = focusY - top.toInt()
                    scrolled = true
                    if (listState.value == 0 && !listState.isScrollInProgress && offset > listState.viewportSize * .55f)
                        listState.scrollTo((offset - listState.viewportSize/5).coerceAtLeast(0))
                }
            }
            PullToRefreshBox(refreshing, refresh, Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.fillMaxSize().onGloballyPositioned { top = it.positionInRoot().y }.verticalScroll(listState).padding(bottom = 12.dp)) {
                    if (compact) {
                        calendar()
                        dayHeader()
                    }
                    if (preferred < 0) {
                        Text("Нет данных на ${target.format(DateTimeFormatter.ofPattern("dd.MM"))}. Открыта сохранённая неделя.",
                            style = type.bodySmall, color = colors.onSurfaceVariant)
                    }
                    if (showChanges) for (slot in pending.filter { id -> rows.none { it.number.toString() == id } }) {
                        Text("Новое · $slot-я пара отменена", color = colors.tertiary, style = type.labelLarge)
                    }
                    if (rows.isEmpty()) {
                        Text("В этот день пар нет", Modifier.padding(vertical = 24.dp))
                    }
                    key(title, index) {
                        AnimatedPairs(rows) { i, row ->
                            val (subject, details, room, added, before) = row.entry
                            val number = row.number.toString()
                            val full = remember(supplement,start,index,row,showChanges,detailsOnly,officialNames) {
                                if (officialNames) null else
                                if (detailsOnly) subjects?.resolveSubject(subject)
                                else supplement?.info(start,index,showChanges,row)
                            }
                            val slot = line.schedule.find { it.number == row.number }
                            val active = slot != null && slot == line.active && !subject.cancelled()
                            val upcoming = line.inBreak && slot != null && slot == line.next
                            val past = minute != null && slot != null && minute >= slot.end
                            val teacher = remember(details, room) {
                                if (room.isEmpty()) details else details.split(" · ").filterNot { it == room }.joinToString(" · ")
                            }
                            if (i > 0 && row.first) {
                                PauseDivider(line.pauseBefore(row.number),dense)
                            }
                            var expanded by remember(title,index,row) { mutableStateOf(false) }
                            if (expanded) PairSheet(row,full,slot?.text,date) { expanded = false }
                            val action = Modifier.clickable(onClickLabel = "Подробности пары") { expanded = true }
                                .then(if (row.first && slot != null && slot == (line.active ?: line.next))
                                    Modifier.onGloballyPositioned { if (!scrolled) focusY = it.positionInRoot().y.toInt() } else Modifier)
                                .replacementPulse(added && showChanges && number in pending, row)
                            val emphasis = when {
                                active -> Modifier.background(colors.primaryContainer, MaterialTheme.shapes.large).padding(10.dp)
                                past -> Modifier.alpha(0.68f)
                                else -> Modifier
                            }
                            Column(Modifier.fillMaxWidth().then(action).then(emphasis).heightIn(min = if (dense && !added) 38.dp else 48.dp).padding(vertical = rowPadding)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (!row.first) Spacer(Modifier.width((if (dense) 28.dp else 36.dp) * scale))
                                    else Surface(shape = CircleShape,
                                        color = if (active) colors.surface else if (added) colors.tertiaryContainer else colors.surfaceContainerHigh) {
                                        Box(Modifier.size((if (dense) 28.dp else 36.dp) * scale), contentAlignment = Alignment.Center) {
                                            if (active) {
                                                val progress by animateFloatAsState(slot!!.progress(minute!!), label = "Ход пары")
                                                CircularProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxSize(),
                                                    strokeWidth = 3.dp, trackColor = colors.surfaceContainerHighest)
                                            }
                                            Text(number, style = type.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        if (row.first && slot != null) {
                                            val left = if (active) " · ещё " + durationLabel(slot.end - minute!!) else ""
                                            Text(slot.text + left, style = type.labelLarge.copy(fontFeatureSettings = "tnum"),
                                                color = when {
                                                    active -> colors.onPrimaryContainer
                                                    upcoming -> colors.primary
                                                    else -> colors.onSurfaceVariant
                                                })
                                        }
                                        if (showChanges && number in pending && row.first)
                                            Text("Новое", color = colors.primary, style = type.labelLarge)
                                        if (added) Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text("Замена", style = type.labelMedium, color = colors.tertiary, fontWeight = FontWeight.Bold)
                                            CompositionLocalProvider(LocalContentColor provides colors.tertiary) {
                                                Glyph("", if (expanded) 5 else 0, 16)
                                            }
                                        }
                                        Text(full?.name ?: subject, style = if (dense) type.titleSmall else type.titleMedium, fontWeight = FontWeight.SemiBold)
                                        if (teacher.isNotBlank()) Text(teacher, style = if (dense) type.bodySmall else type.bodyMedium, color = colors.onSurfaceVariant)
                                        if (scale > 1.3f && room.isNotBlank()) Text("Ауд. $room", color = colors.onSurfaceVariant)
                                    }
                                    if (room.isNotBlank() && scale <= 1.3f) {
                                        Column(Modifier.padding(start = 8.dp).widthIn(max = 86.dp),
                                            horizontalAlignment = Alignment.End) {
                                            if (!dense) Text("ауд.", style = type.labelSmall, color = colors.onSurfaceVariant)
                                            Text(room, color = if (upcoming) colors.primary else colors.onSurface, style = if (upcoming) type.headlineSmall else if (dense) type.titleSmall else type.titleMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }

                            }
                        }
                    }
                }
            }
            if (!compact) {
                calendar()
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

@Composable
internal fun Glyph(label: String, kind: Int, sizeDp: Int = 24) {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(sizeDp.dp).semantics { if (label.isNotBlank()) contentDescription = label }) {
        val u = size.width / 24f
        fun pt(x: Int, y: Int) = Offset(x * u, y * u)
        fun line(a: Offset, b: Offset) = drawLine(ink, a, b, 2*u, StrokeCap.Round)
        when (kind) {
            2 -> for (y in listOf(5,12,19)) drawCircle(ink, 2*u, pt(12,y))
            3 -> {
                drawCircle(ink, 7*u, pt(10,10), style = Stroke(2*u))
                line(pt(15,15), pt(21,21))
            }
            4 -> { line(pt(6,6),pt(18,18)); line(pt(18,6),pt(6,18)) }
            5 -> { line(pt(7,15),pt(12,10)); line(pt(12,10),pt(17,15)) }
            0 -> { line(pt(7,10), pt(12,15)); line(pt(12,15), pt(17,10)) }
            else -> {
                val tip = pt(12+3*kind,12)
                line(pt(12-3*kind,6), tip)
                line(tip, pt(12-3*kind,18))
            }
        }
    }
}

private val roomNumber = Regex("[0-9]{1,4}[а-яА-Яa-zA-Z]?")
private val trailingRoom = Regex(" · ([0-9]{1,4}[а-яА-Яa-zA-Z]?)$")

// Owned by one WeekView. A new snapshot discards both caches together.
internal class SchedulePages(private val weeks: JSONArray) {
    private val flags = arrayOfNulls<BooleanArray>(weeks.length())
    private val pages = mutableMapOf<Triple<Int, Int, Boolean>, List<PairRow>>()

    fun changes(week: Int): BooleanArray {
        flags[week]?.let { return it }
        val value = weeks.getJSONObject(week)
        val days = value.getJSONArray("days")
        val original = value.optJSONArray("original")
        return BooleanArray(days.length()) { day ->
            val base = original?.optJSONArray(day) ?: return@BooleanArray false
            val actual = days.getJSONObject(day).getJSONArray("lessons")
            base.length() != actual.length() || (0 until actual.length()).any { i ->
                val now = actual.getJSONObject(i)
                val old = base.getJSONObject(i)
                now.optBoolean("added") || now.optString("number") != old.optString("number") ||
                    now.optString("subject") != old.optString("subject") ||
                    now.optString("details") != old.optString("details") ||
                    now.optString("room") != old.optString("room")
            }
        }.also { flags[week] = it }
    }

    fun rows(week: Int, day: Int, showChanges: Boolean): List<PairRow> {
        val useBase = !showChanges && changes(week)[day]
        return pages.getOrPut(Triple(week, day, useBase)) {
            val value = weeks.getJSONObject(week)
            val base = value.optJSONArray("original")?.optJSONArray(day)
            val lessons = if (useBase) requireNotNull(base)
                else value.getJSONArray("days").getJSONObject(day).getJSONArray("lessons")
            val slots = (0 until lessons.length()).map { lessons.getJSONObject(it) }
                .groupBy { it.getInt("number") }
            pairRows(slots.mapValues { (slot, entries) ->
                entries.map { lesson -> pairEntry(lesson, slot.toString(), base) }
            })
        }
    }
}

private fun pairEntry(lesson: JSONObject, number: String, base: JSONArray?): PairEntry {
    val added = lesson.optBoolean("added")
    val details = lesson.optString("details").spaceInitials().pairWording()
    val room = lesson.optString("room").ifBlank {
        details.substringAfterLast(" · ", "").takeIf {
            it.matches(roomNumber)
        }.orEmpty()
    }
    val replaced = if (added) base else null
    val before = (0 until (replaced?.length() ?: 0)).map { replaced!!.getJSONObject(it) }
        .filter { it.optString("number") == number }
        .joinToString("\n") {
            val previousDetails = it.optString("details").spaceInitials().pairWording().replace(
                trailingRoom, " · ауд. $1")
            listOf(it.optString("subject").pairWording(),previousDetails)
                .filter(String::isNotBlank).joinToString("\n")
        }
    return PairEntry(lesson.getString("subject").pairWording(), details, room, added, before)
}

@Composable
private fun PauseDivider(pause: PairPause?, dense: Boolean) {
    val colors = MaterialTheme.colorScheme
    if (pause == null) {
        HorizontalDivider(color = colors.outlineVariant)
        return
    }
    val live = pause.remaining != null
    val accent = if (live) colors.primary else colors.onSurfaceVariant
    val rule = if (live) colors.primary.copy(alpha = 0.4f) else colors.outlineVariant.copy(alpha = 0.65f)
    Row(Modifier.fillMaxWidth().padding(vertical = if (dense) 0.dp else 2.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.weight(1f),color = rule)
        val label = pause.label
        Text(label, modifier = Modifier.clearAndSetSemantics {
            contentDescription = if (live || pause.window) label else "Перемена $label"
        }, color = accent,style = if (live || pause.window) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelSmall,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        HorizontalDivider(Modifier.weight(1f),color = rule)
    }
}
