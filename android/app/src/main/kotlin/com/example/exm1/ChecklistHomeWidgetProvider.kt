package com.example.exm1

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Build
import android.view.View
import android.widget.RemoteViews
import org.json.JSONArray
import kotlin.random.Random

class ChecklistHomeWidgetProvider : AppWidgetProvider() {
 companion object {
  private const val PREFS = "checklist_home_widget"
  private const val ACTION_ROTATE = "com.example.exm1.ROTATE_CHECKLIST_WIDGET"
  private const val ACTION_REFRESH = "com.example.exm1.REFRESH_CHECKLIST_WIDGET"
  private const val REQUEST_ROTATE = 7103
  private const val REQUEST_REFRESH = 7104

  fun saveBoardsSnapshot(context: Context, boardsJson: String, selectedBoardId: String) {
   context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    .putString("boardsJson", boardsJson)
    .putString("selectedBoardId", selectedBoardId)
    .commit()
  }

  fun saveAndRefresh(context: Context, title: String, items: List<String>,
      backgroundColor: Int, textColor: Int, fontFamily: String) {
   context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    .putString("title", title)
    .putString("items", items.joinToString("\n"))
    .putInt("backgroundColor", backgroundColor)
    .putInt("textColor", textColor)
    .putString("fontFamily", fontFamily)
    .commit()
   refreshAll(context)
   scheduleNextRotation(context)
  }

  fun configureRotation(context: Context, enabled: Boolean, intervalMinutes: Int) {
   context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    .putBoolean("autoRotate", enabled)
    .putInt("rotationIntervalMinutes", intervalMinutes.coerceIn(2, 120))
    .commit()
   scheduleNextRotation(context)
  }

  fun scheduleNextRotation(context: Context) {
   val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
   val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
   val intent = Intent(context, ChecklistHomeWidgetProvider::class.java).setAction(ACTION_ROTATE)
   val pending = PendingIntent.getBroadcast(context, REQUEST_ROTATE, intent,
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   alarmManager.cancel(pending)

   val widgetIds = AppWidgetManager.getInstance(context)
    .getAppWidgetIds(ComponentName(context, ChecklistHomeWidgetProvider::class.java))
   val boards = parseBoards(prefs.getString("boardsJson", null))
   if (!prefs.getBoolean("autoRotate", false) || widgetIds.isEmpty() || boards.length() < 2) return

   val minutes = prefs.getInt("rotationIntervalMinutes", 15).coerceIn(2, 120)
   val triggerAt = System.currentTimeMillis() + minutes * 60_000L
   // Inexact, idle-aware alarm: no special exact-alarm permission is required.
   // Android may defer it during Doze or under vendor battery restrictions.
   alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
  }

  private fun parseBoards(raw: String?): JSONArray {
   if (raw.isNullOrBlank()) return JSONArray()
   return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
  }

  private fun rotateToNextBoard(context: Context) {
   val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
   val boards = parseBoards(prefs.getString("boardsJson", null))
   val candidates = (0 until boards.length()).mapNotNull { boards.optJSONObject(it) }
    .filter { it.optString("id").isNotBlank() && it.optString("title").isNotBlank() }
   if (candidates.size < 2) return

   val currentId = prefs.getString("selectedBoardId", "") ?: ""
   val choices = candidates.filter { it.optString("id") != currentId }
   val next = choices[Random.nextInt(choices.size)]
   val output = next.optJSONArray("items") ?: JSONArray()
   val items = ArrayList<String>()
   for (index in 0 until output.length()) {
    val value = output.optString(index, "").trim()
    if (value.isNotEmpty()) items.add(value)
   }
   val nextId = next.optString("id")
   val nextTitle = next.optString("title", "چک‌لیست")
   prefs.edit().putString("selectedBoardId", nextId)
    .putString("title", nextTitle).putString("items", items.joinToString("\n")).commit()
   context.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE).edit()
    .putString("flutter.selectedWidgetBoardId", nextId).apply()
   refreshAll(context)
  }

  fun refreshAll(context: Context) {
   val manager = AppWidgetManager.getInstance(context)
   manager.getAppWidgetIds(ComponentName(context, ChecklistHomeWidgetProvider::class.java))
    .forEach { render(context, manager, it) }
  }

  fun showBoard(context: Context, title: String, items: List<String>) {
   context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
    .putString("title", title).putString("items", items.joinToString("\n")).commit()
   refreshAll(context)
  }

  fun render(context: Context, manager: AppWidgetManager, id: Int) {
   val p = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
   val v = RemoteViews(context.packageName, R.layout.checklist_home_widget)
   val title = p.getString("title", "چک‌لیست‌های من") ?: "چک‌لیست‌های من"
   val items = p.getString("items", "") ?: ""
   val content = if (items.isBlank()) "این چک‌لیست هنوز موردی ندارد" else items
   val font = p.getString("fontFamily", "sans") ?: "sans"
   val fontVariants = mapOf(
    "sans" to Triple(R.id.widget_title, R.id.widget_content_sans, R.id.widget_footer),
    "serif" to Triple(R.id.widget_title_serif, R.id.widget_content_serif, R.id.widget_footer_serif),
    "mono" to Triple(R.id.widget_title_mono, R.id.widget_content_mono, R.id.widget_footer_mono),
    "condensed" to Triple(R.id.widget_title_condensed, R.id.widget_content_condensed, R.id.widget_footer_condensed),
    "casual" to Triple(R.id.widget_title_casual, R.id.widget_content_casual, R.id.widget_footer_casual)
   )
   val active = fontVariants[font] ?: fontVariants.getValue("sans")
   val allTextViews = fontVariants.values.flatMap { listOf(it.first, it.second, it.third) }
   fontVariants.values.forEach { ids ->
    v.setTextViewText(ids.first, title)
    v.setTextViewText(ids.second, content)
   }
   val textColor = p.getInt("textColor", 0xFFFFFFFF.toInt())
   allTextViews.forEach { viewId ->
    v.setTextColor(viewId, textColor)
    v.setViewVisibility(viewId, if (viewId == active.first || viewId == active.second || viewId == active.third) View.VISIBLE else View.GONE)
   }
   val backgroundColor = p.getInt("backgroundColor", 0xFF202124.toInt())
   // Use SRC_IN so the selected color replaces the drawable's base color
   // instead of being multiplied with the old dark gradient.
   if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
    v.setColorStateList(
     R.id.widget_root,
     "setBackgroundTintList",
     ColorStateList.valueOf(backgroundColor)
    )
   } else {
    // RemoteViews exposes ColorStateList tinting only on API 31+.
    // On older Android versions set the exact selected background color.
    v.setInt(R.id.widget_root, "setBackgroundColor", backgroundColor)
   }
   // Keep the divider visually consistent with the chosen text color.
   v.setInt(R.id.widget_divider, "setBackgroundColor", textColor)
   val pi = PendingIntent.getActivity(context, 7102,
    Intent(context, ChecklistPickerActivity::class.java),
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   v.setOnClickPendingIntent(R.id.widget_root, pi)
   val refreshIntent = Intent(context, ChecklistHomeWidgetProvider::class.java).setAction(ACTION_REFRESH)
   val refreshPending = PendingIntent.getBroadcast(context, REQUEST_REFRESH, refreshIntent,
    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
   v.setOnClickPendingIntent(R.id.widget_refresh_button, refreshPending)
   manager.updateAppWidget(id, v)
  }
 }

 override fun onReceive(context: Context, intent: Intent) {
  super.onReceive(context, intent)
  when (intent.action) {
   "android.intent.action.BOOT_COMPLETED" -> scheduleNextRotation(context)
   ACTION_REFRESH -> {
    // Manual refresh always advances to a different non-archived checklist
    // when at least two are available, then redraws using saved appearance.
    rotateToNextBoard(context)
    refreshAll(context)
    // Keep the configured automatic schedule alive without changing its settings.
    scheduleNextRotation(context)
   }
   ACTION_ROTATE -> {
    val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    if (prefs.getBoolean("autoRotate", false)) {
     rotateToNextBoard(context)
     scheduleNextRotation(context)
    }
   }
  }
 }

 override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
  ids.forEach { render(context, manager, it) }
  scheduleNextRotation(context)
 }

 override fun onDisabled(context: Context) {
  val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
  val intent = Intent(context, ChecklistHomeWidgetProvider::class.java).setAction(ACTION_ROTATE)
  val pending = PendingIntent.getBroadcast(context, REQUEST_ROTATE, intent,
   PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
  alarmManager.cancel(pending)
 }
}
