package by.kbp.schedule

import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.webkit.*
import org.json.*
import java.time.LocalDate
import kotlinx.coroutines.*

// Shared by the picker, timetable, imports and background jobs. Never retain a WebView.
internal object ScheduleScript {
    @Volatile private var source: String? = null

    fun read(context: android.content.Context): String = source ?: synchronized(this) {
        source ?: context.assets.open("read.js").bufferedReader().use { it.readText() }
            .also { source = it }
    }
}

internal const val CHECK_NOTICE = "Сайт КБП не завершил проверку браузера. Попробуйте позже или откройте сайт в браузере."
internal const val DATA_NOTICE = "Сайт не вернул полное расписание этой группы."

internal fun checkedSchedule(result: JSONObject, group: String, today: LocalDate): JSONArray? {
    val weeks = result.optJSONArray("weeks") ?: return null
    val names = result.optJSONArray("groupNames") ?: return null
    val rows = result.optJSONArray("rowNumbers") ?: return null
    if (!validWeeks(weeks) || weeks.length() != 2 || rows.length() != 2) return null
    if ((0 until names.length()).none { names.optString(it).equals(group,true) }) return null
    val starts = (0..1).map { i ->
        val numbers = rows.optJSONArray(i) ?: return null
        if (numbers.length() < 8 || (0..7).any { numbers.optString(it) != (it+1).toString() }) return null
        weekStart(weeks.getJSONObject(i).optString("title"),today) ?: return null
    }
    if (rows.optJSONArray(0).toString() != rows.optJSONArray(1).toString() ||
        starts[0].plusWeeks(1) != starts[1] ||
        starts[0].isBefore(today.minusDays(13)) || starts[0].isAfter(today.plusDays(7))) return null
    return weeks
}

// Callbacks, cancellation and writes all run on the main looper. A newer write wins
// even when a background job and an open activity started in the same minute.
internal class OnlineRefresh(
    private val view: WebView,
    private val url: String,
    private val group: String?,
    private val complete: (String?) -> Unit
) : WebViewClient() {
    private val parsing = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val handler = Handler(Looper.getMainLooper())
    private val context = view.context.applicationContext
    private val prefs = context.schedulePrefs
    private val version = prefs.getLong("revision:$url",0L)
    private val began = android.os.SystemClock.elapsedRealtime()
    private var stopped = false
    private var retry = 0
    private var pageGeneration = 0
    private var lastError = "Сайт КБП не ответил вовремя."
    private val script = parsing.async(Dispatchers.IO) {
        runCatching { ScheduleScript.read(context) +
            "\nif (document.readyState === 'complete') readSchedule()" }.getOrNull()
    }

    fun start() {
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            cacheMode = WebSettings.LOAD_NO_CACHE
        }
        view.webViewClient = this
        if (!allowed(url)) return finish(DATA_NOTICE)
        handler.postDelayed({ finish(lastError) },30000)
        view.loadUrl(url)
    }

    fun cancel() {
        stopped = true
        parsing.cancel()
        handler.removeCallbacksAndMessages(null)
    }

    private fun finish(message: String?) {
        if (stopped) return
        cancel()
        val now = System.currentTimeMillis()
        val editor = prefs.edit().putLong("lastQuery", now)
            .putLong("lastDuration", android.os.SystemClock.elapsedRealtime() - began)
            .putString("lastStatus", (group ?: "Список групп") + " · " + (message ?: "Доступен"))
        if (message == null && group != null) editor.putLong("lastSync", now)
        editor.apply()
        complete(message)
    }

    override fun shouldOverrideUrlLoading(v: WebView, request: WebResourceRequest) =
        !allowed(request.url.toString())

    override fun onRenderProcessGone(v: WebView, detail: RenderProcessGoneDetail): Boolean {
        finish("Браузер Android остановился. Повторите загрузку.")
        return true
    }

    override fun onPageStarted(v: WebView, page: String, icon: android.graphics.Bitmap?) {
        pageGeneration++
    }

    private fun retryOnce(message: String) {
        if (stopped) return
        lastError = message
        if (retry++ > 0) return finish(message)
        val generation = ++pageGeneration
        handler.postDelayed({ if (!stopped && generation == pageGeneration) view.loadUrl(url) },2200)
    }

    override fun onReceivedError(v: WebView, request: WebResourceRequest, error: WebResourceError) {
        if (!request.isForMainFrame) return
        when (error.errorCode) {
            ERROR_CONNECT, ERROR_HOST_LOOKUP, ERROR_TIMEOUT, ERROR_IO ->
                retryOnce("Не удалось подключиться к kbp.by. Проверьте сеть.")
            else -> finish("Не удалось открыть страницу КБП в Android WebView.")
        }
    }

    override fun onReceivedHttpError(v: WebView, request: WebResourceRequest, response: WebResourceResponse) {
        if (!request.isForMainFrame) return
        when (response.statusCode) {
            429 -> finish("Сайт ограничил частоту запросов. Попробуйте позже.")
            502,504 -> retryOnce("Сайт КБП временно недоступен.")
            else -> lastError = "Сайт КБП вернул ошибку ${response.statusCode}."
        }
    }

    override fun onPageFinished(v: WebView, page: String) {
        if (stopped || !allowed(page) || page != v.url) return
        val title = v.title.orEmpty()
        if (title.contains("one moment",true) || title.contains("секундочку",true)) {
            lastError = CHECK_NOTICE
            // The verification page navigates itself. Do not reload or parse it.
            return
        }
        if (group != null && Uri.parse(page).getQueryParameter("id") != Uri.parse(url).getQueryParameter("id")) {
            lastError = DATA_NOTICE
            return
        }
        inspect(page, pageGeneration, 0)
    }

    private fun inspect(page: String, generation: Int, attempt: Int) {
        if (stopped || generation != pageGeneration || page != view.url) return
        parsing.launch {
            val js = script.await()
            if (stopped || generation != pageGeneration || page != view.url) return@launch
            if (js == null) return@launch finish("Не удалось прочитать обработчик расписания.")
            evaluate(js, page, generation, attempt)
        }
    }

    private fun evaluate(js: String, page: String, generation: Int, attempt: Int) {
        view.evaluateJavascript(js) { raw ->
            if (stopped || generation != pageGeneration || page != view.url) return@evaluateJavascript
            parsing.launch {
                val parsed = withContext(Dispatchers.Default) {
                    runCatching {
                        val result = JSONObject(raw)
                        if (group == null) result.optJSONObject("groups")
                        else checkedSchedule(result, group, LocalDate.now(zone))
                    }.getOrNull()
                }
                if (stopped || generation != pageGeneration || page != view.url) return@launch
                val accepted = when {
                    group == null && parsed is JSONObject -> context.saveDirectory(parsed)
                    group != null && parsed is JSONArray -> {
                        val commit = withContext(Dispatchers.Default) {
                            context.prepareOnline(group, url, parsed, transferValidated = true)
                        }
                        if (stopped || generation != pageGeneration || page != view.url) return@launch
                        if (prefs.getLong("revision:$url",0L) == version) commit()
                        true
                    }
                    else -> false
                }
                if (accepted) return@launch finish(null)
                lastError = if (group == null) "Список групп не обновился." else DATA_NOTICE
                if (attempt < 3) handler.postDelayed({ inspect(page,generation,attempt+1) }, 800L shl attempt)
                else finish(lastError)
            }
        }
    }
}
