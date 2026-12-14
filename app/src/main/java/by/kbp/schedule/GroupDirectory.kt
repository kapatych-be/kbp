package by.kbp.schedule

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONObject

internal fun SharedPreferences.directoryDue(now: Long = System.currentTimeMillis()) =
    now - getLong("groupsSaved", 0) !in 0L until 86_400_000L &&
        now - getLong("groupsAttempt", 0) !in 0L until 900_000L

internal fun Context.saveDirectory(links: JSONObject): Boolean {
    val prefs = schedulePrefs
    val previous = JSONObject(prefs.getString("groups", null)
        ?: assets.open("groups.json").bufferedReader().use { it.readText() })
    val path = Regex(Regex.escape(HOME + "?page=stable&cat=group&id=") + "[0-9]+")
    val names = links.keys().asSequence().toList()
    if (names.isEmpty() || names.size * 2 < previous.length() ||
        names.any { it.isBlank() || !path.matches(links.optString(it)) } ||
        names.map { links.getString(it) }.distinct().size != names.size) return false

    val oldNames = previous.keys().asSequence().toList()
    val home = prefs.getString("selected", null)
    val subscriptions = prefs.subscriptions(previous)
    val edit = prefs.edit()
    // A site ID can be recycled. Read the old snapshot before applying any moves,
    // including swaps. Invalidate outstanding requests for both affected URLs.
    val oldByUrl = oldNames.associateBy { previous.getString(it) }
    val newByUrl = names.associateBy { links.getString(it) }
    val keys = listOf("", "backup:", "time:", "backupTime:")
    for (url in oldByUrl.keys + newByUrl.keys) {
        val name = newByUrl[url]
        if (oldByUrl[url] == name) continue
        val from = name?.let { previous.optString(it) }?.takeIf { it.isNotBlank() }
        for (prefix in keys) edit.putString(prefix + url, from?.let { prefs.getString(prefix + it, null) })
        edit.remove("attemptJob:$url").remove("lastOnline:$url").remove("attempt:$url").putLong("revision:$url", System.nanoTime())
    }
    for (removed in oldNames.filterNot { links.has(it) }) {
        edit.remove("archive:$removed").remove("rasp:$removed").remove("history:$removed").remove("unread:$removed")
        for (prefix in listOf("archive","history","unread","time","attemptJob","lastOnline","revision"))
            edit.remove("$prefix:rasp:$removed")
        for (type in listOf("replace", "cancel", "week")) edit.remove("alert:$removed:$type")
    }
    edit.putString("recent", prefs.getString("recent", "").orEmpty().lines()
        .filter { links.has(it) }.joinToString("\n"))
    if (home != null && !links.has(home)) edit.remove("selected")
    if (subscriptions.isNotEmpty()) {
        saveSubscriptions(subscriptions.filterKeys { links.has(it) }.mapValues { links.getString(it.key) })
    }
    edit.putString("groups", links.toString()).putLong("groupsSaved", System.currentTimeMillis()).apply()
    return true
}
