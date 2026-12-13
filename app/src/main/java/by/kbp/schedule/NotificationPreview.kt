package by.kbp.schedule

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun NotificationPreview(group: String, back: () -> Unit) {
    val context = LocalContext.current
    var week by rememberSaveable { mutableStateOf(false) }
    var result by rememberSaveable { mutableStateOf("") }
    var blocked by rememberSaveable { mutableStateOf(false) }
    fun send() {
        blocked = !context.alertsAllowed()
        result = when {
            blocked -> "Разрешите уведомления в настройках Android и повторите тест."
            runCatching { context.previewAlert(group, week) }.isFailure -> "Не удалось отправить уведомление."
            week -> "Отправлен пример на следующую неделю."
            else -> "Отправлен пример на ближайший учебный день."
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { send() }
    fun test(forWeek: Boolean) {
        week = forWeek
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else send()
    }
    AlertDialog(onDismissRequest = back,
        title = { Text("Тест уведомлений · $group") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Пример появится сразу в панели уведомлений. Подписка и расписание останутся прежними.")
                FilledTonalButton(onClick = { test(false) }, modifier = Modifier.fillMaxWidth()) { Text("Ближайший учебный день") }
                FilledTonalButton(onClick = { test(true) }, modifier = Modifier.fillMaxWidth()) { Text("Следующая неделя") }
                if (result.isNotEmpty()) Text(result)
                if (blocked) TextButton(onClick = {
                    context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                }) { Text("Настройки Android") }
            }
        },
        confirmButton = { TextButton(onClick = back) { Text("Назад") } })
}
