package com.example

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

data class ReminderItem(
    val id: Int,
    val message: String,
    val triggerAtMillis: Long,
    val isFired: Boolean = false,
)

data class ParsedReminder(
    val delayMinutes: Int,
    val message: String,
    val triggerAtMillis: Long,
)

object ReminderManager {
    private const val TAG = "NovaReminders"
    const val CHANNEL_ID = "nova_reminders_channel"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_REMINDER_MESSAGE = "extra_reminder_message"

    private val idCounter = AtomicInteger((System.currentTimeMillis() and 0x7FFF).toInt() + 1000)

    private val numberWords = mapOf(
        "a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5,
        "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "fifteen" to 15,
        "twenty" to 20, "thirty" to 30, "forty" to 40, "forty-five" to 45, "fifty" to 50,
    )

    private val remindRegex = Regex(
        """remind\s+me\s+in\s+(\d+|a|an|one|two|three|four|five|six|seven|eight|nine|ten|fifteen|twenty|thirty|forty-five|fifty)\s*(minute|minutes|min|mins|hour|hours|hr|hrs)\s+to\s+(.+)""",
        RegexOption.IGNORE_CASE,
    )

    fun parseReminder(text: String, nowMillis: Long = System.currentTimeMillis()): ParsedReminder? {
        val match = remindRegex.find(text.trim()) ?: return null
        val rawNum = match.groupValues[1].lowercase()
        val unit = match.groupValues[2].lowercase()
        val rawMessage = match.groupValues[3].trim().trimEnd('.', '!', '?')
        if (rawMessage.isBlank()) return null

        val value = rawNum.toIntOrNull() ?: numberWords[rawNum] ?: return null
        val minutes = if (unit.startsWith("h")) value * 60 else value
        if (minutes <= 0 || minutes > 60 * 24 * 30) return null

        val triggerAt = nowMillis + minutes * 60_000L
        return ParsedReminder(
            delayMinutes = minutes,
            message = rawMessage.replaceFirstChar { it.uppercase() },
            triggerAtMillis = triggerAt,
        )
    }

    fun loadReminders(context: Context): List<ReminderItem> {
        val raw = NovaPrefs.prefs(context).getString(NovaPrefs.KEY_REMINDERS_JSON, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optInt("id", 0)
                    val message = obj.optString("message").trim()
                    val triggerAt = obj.optLong("triggerAtMillis", 0L)
                    val isFired = obj.optBoolean("isFired", false)
                    if (id != 0 && message.isNotEmpty() && triggerAt > 0L) {
                        add(ReminderItem(id = id, message = message, triggerAtMillis = triggerAt, isFired = isFired))
                    }
                }
            }.sortedBy { it.triggerAtMillis }
        }.getOrDefault(emptyList())
    }

    private fun saveReminders(context: Context, items: List<ReminderItem>) {
        val arr = JSONArray()
        items.forEach { item ->
            arr.put(
                JSONObject()
                    .put("id", item.id)
                    .put("message", item.message)
                    .put("triggerAtMillis", item.triggerAtMillis)
                    .put("isFired", item.isFired)
            )
        }
        NovaPrefs.prefs(context).edit()
            .putString(NovaPrefs.KEY_REMINDERS_JSON, arr.toString())
            .apply()
        NovaState.updateReminders(items.filterNot { it.isFired }.sortedBy { it.triggerAtMillis })
    }

    fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.reminder_channel_name),
                NotificationManager.IMPORTANCE_HIGH,
            ).apply {
                description = context.getString(R.string.reminder_channel_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    fun canScheduleExactAlarms(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    fun scheduleReminder(context: Context, message: String, triggerAtMillis: Long): ReminderItem {
        ensureChannel(context)
        val item = ReminderItem(
            id = idCounter.incrementAndGet(),
            message = message.trim(),
            triggerAtMillis = triggerAtMillis,
            isFired = false,
        )
        val existing = loadReminders(context).filterNot { it.isFired }.toMutableList()
        existing.add(item)
        saveReminders(context, existing)
        scheduleAlarm(context, item)
        return item
    }

    private fun scheduleAlarm(context: Context, item: ReminderItem) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pendingIntent = buildPendingIntent(context, item)
        try {
            if (canScheduleExactAlarms(context)) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pendingIntent)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pendingIntent)
            }
        } catch (se: SecurityException) {
            Log.w(TAG, "Exact alarm denied, falling back to inexact alarm", se)
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, item.triggerAtMillis, pendingIntent)
        }
    }

    fun cancelReminder(context: Context, id: Int) {
        val current = loadReminders(context)
        val target = current.find { it.id == id }
        if (target != null) {
            val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            am.cancel(buildPendingIntent(context, target))
        }
        saveReminders(context, current.filterNot { it.id == id })
    }

    fun markFired(context: Context, id: Int) {
        val updated = loadReminders(context).filterNot { it.id == id }
        saveReminders(context, updated)
    }

    fun reschedulePendingAlarms(context: Context) {
        ensureChannel(context)
        val now = System.currentTimeMillis()
        val pending = loadReminders(context).filter { !it.isFired && it.triggerAtMillis > now - 60_000L }
        pending.forEach { item ->
            val adjusted = if (item.triggerAtMillis < now) {
                item.copy(triggerAtMillis = now + 5_000L)
            } else {
                item
            }
            scheduleAlarm(context, adjusted)
        }
        saveReminders(context, pending)
    }

    private fun buildPendingIntent(context: Context, item: ReminderItem): PendingIntent {
        val intent = Intent(context, ReminderReceiver::class.java).apply {
            putExtra(EXTRA_REMINDER_ID, item.id)
            putExtra(EXTRA_REMINDER_MESSAGE, item.message)
        }
        return PendingIntent.getBroadcast(
            context,
            item.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(ReminderManager.EXTRA_REMINDER_ID, 0)
        val message = intent.getStringExtra(ReminderManager.EXTRA_REMINDER_MESSAGE) ?: return

        ReminderManager.ensureChannel(context)
        ReminderManager.markFired(context, id)

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            context,
            id,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val canNotify = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

        if (canNotify) {
            val notification = NotificationCompat.Builder(context, ReminderManager.CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.reminder_notification_title))
                .setContentText(message)
                .setStyle(NotificationCompat.BigTextStyle().bigText(message))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(contentIntent)
                .build()
            NotificationManagerCompat.from(context).notify(id.takeIf { it != 0 } ?: 2001, notification)
        }

        // Speak aloud through Nova if a voice session is active.
        NovaState.emitSpokenReminder(message)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            ReminderManager.reschedulePendingAlarms(context.applicationContext)
        }
    }
}
