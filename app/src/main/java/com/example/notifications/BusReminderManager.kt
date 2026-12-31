package com.example.notifications

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import com.example.data.models.*
import com.example.data.repository.*
import java.time.*

data class SavedBusReminder(
    val id: Int,
    val busNumber: String,
    val stopName: String,
    val departureTime: String,
    val leadMinutes: Int,
    val repeatWeekdays: Boolean,
    val triggerAtMillis: Long
)

object BusReminderManager {

    const val CHANNEL_ID = "smilabus_reminders"
    const val EXTRA_REMINDER_ID = "extra_reminder_id"
    const val EXTRA_BUS_NUMBER = "extra_bus_number"
    const val EXTRA_STOP_NAME = "extra_stop_name"
    const val EXTRA_DEPARTURE_TIME = "extra_departure_time"
    const val EXTRA_LEAD_MINUTES = "extra_lead_minutes"
    const val EXTRA_REPEAT_WEEKDAYS = "extra_repeat_weekdays"

    private const val PREFS_NAME = "smilabus_reminders_prefs"
    private const val KEY_REMINDERS = "saved_reminders"

    fun ensureNotificationChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "Нагадування про автобуси",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Сповіщення за кілька хвилин до відправлення вашого рейсу"
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun getSavedReminders(context: Context): List<SavedBusReminder> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_REMINDERS, null) ?: return emptyList()
        val now = System.currentTimeMillis()
        val valid = mutableListOf<SavedBusReminder>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val repeat = o.optBoolean("repeatWeekdays", false)
                val triggerAt = o.optLong("triggerAtMillis", 0L)
                // Keep repeating reminders or upcoming one-shot reminders
                if (repeat || triggerAt > now - 60_000L) {
                    valid.add(
                        SavedBusReminder(
                            id = o.optInt("id"),
                            busNumber = o.optString("busNumber"),
                            stopName = o.optString("stopName"),
                            departureTime = o.optString("departureTime"),
                            leadMinutes = o.optInt("leadMinutes", 10),
                            repeatWeekdays = repeat,
                            triggerAtMillis = triggerAt
                        )
                    )
                }
            }
        } catch (_: Exception) {
            return emptyList()
        }
        return valid.sortedBy { it.triggerAtMillis }
    }

    private fun persistReminders(context: Context, list: List<SavedBusReminder>) {
        val arr = JSONArray()
        list.forEach { r ->
            arr.put(JSONObject().apply {
                put("id", r.id)
                put("busNumber", r.busNumber)
                put("stopName", r.stopName)
                put("departureTime", r.departureTime)
                put("leadMinutes", r.leadMinutes)
                put("repeatWeekdays", r.repeatWeekdays)
                put("triggerAtMillis", r.triggerAtMillis)
            })
        }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_REMINDERS, arr.toString())
            .apply()
    }

    private fun next(context:Context,bus:String,stop:String,time:String,lead:Int,repeat:Boolean,date:LocalDate):Long? {
        val repo=BusRepository(context)
        val minute=Transit.minute(time)
        if(minute<0)return null
        for(i in 0L..(if(repeat) 21L else 0L)){
            val d=date.plusDays(i)
            if(repeat && d.dayOfWeek.value>5)continue
            val trigger=d.atStartOfDay().plusMinutes((minute-lead).toLong()).atZone(smilaZone).toInstant().toEpochMilli()
            if(trigger<=System.currentTimeMillis())continue
            if(repo.calls(ScheduleDay(d)).any{it.bus.number==bus && it.minute==minute && Transit.key(it.stop)==Transit.key(stop)})return trigger
        }
        return null
    }

    fun restore(context:Context){
        for(r in getSavedReminders(context)){
            val date=Instant.ofEpochMilli(r.triggerAtMillis).atZone(smilaZone).plusMinutes(r.leadMinutes.toLong()).toLocalDate()
            val trigger=next(context,r.busNumber,r.stopName,r.departureTime,r.leadMinutes,r.repeatWeekdays,
                if(r.repeatWeekdays)maxOf(date,LocalDate.now(smilaZone)) else date)
            if(trigger==null)cancelReminder(context,r.id)
            else {
                val saved=r.copy(triggerAtMillis=trigger)
                scheduleAlarmInternal(context,saved)
                persistReminders(context,getSavedReminders(context).filterNot{it.id==r.id}+saved)
            }
        }
    }

    fun scheduleReminder(
        context: Context,
        busNumber: String,
        stopName: String,
        departureTime: String,
        leadMinutes: Int,
        repeatWeekdays: Boolean, serviceDate:LocalDate=LocalDate.now(smilaZone)
    ): SavedBusReminder? {
        ensureNotificationChannel(context)
        val triggerAt = next(context,busNumber,stopName,departureTime,leadMinutes,repeatWeekdays,serviceDate) ?: return null
        val id = "$busNumber|$stopName|$departureTime|$leadMinutes|$serviceDate".hashCode() and 0x7FFFFFFF

        val reminder = SavedBusReminder(
            id = id,
            busNumber = busNumber,
            stopName = stopName,
            departureTime = departureTime,
            leadMinutes = leadMinutes,
            repeatWeekdays = repeatWeekdays,
            triggerAtMillis = triggerAt
        )

        scheduleAlarmInternal(context, reminder)

        val updated = getSavedReminders(context)
            .filterNot { it.id == id }
            .plus(reminder)
        persistReminders(context, updated)
        return reminder
    }

    fun rescheduleNextWeekday(context: Context, reminder: SavedBusReminder) {
        if (!reminder.repeatWeekdays) {
            removeReminderFromStorage(context, reminder.id)
            return
        }
        val nextTrigger=next(context,reminder.busNumber,reminder.stopName,reminder.departureTime,reminder.leadMinutes,true,LocalDate.now(smilaZone).plusDays(1))
            ?: return removeReminderFromStorage(context,reminder.id)
        val next = reminder.copy(triggerAtMillis = nextTrigger)
        scheduleAlarmInternal(context, next)
        val updated = getSavedReminders(context)
            .filterNot { it.id == next.id }
            .plus(next)
        persistReminders(context, updated)
    }

    fun cancelReminder(context: Context, reminderId: Int) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BusReminderReceiver::class.java)
        val pi = PendingIntent.getBroadcast(
            context,
            reminderId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        alarmManager.cancel(pi)
        removeReminderFromStorage(context, reminderId)
    }

    private fun removeReminderFromStorage(context: Context, reminderId: Int) {
        val updated = getSavedReminders(context).filterNot { it.id == reminderId }
        persistReminders(context, updated)
    }

    private fun scheduleAlarmInternal(context: Context, reminder: SavedBusReminder) {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(context, BusReminderReceiver::class.java).apply {
            putExtra(EXTRA_REMINDER_ID, reminder.id)
            putExtra(EXTRA_BUS_NUMBER, reminder.busNumber)
            putExtra(EXTRA_STOP_NAME, reminder.stopName)
            putExtra(EXTRA_DEPARTURE_TIME, reminder.departureTime)
            putExtra(EXTRA_LEAD_MINUTES, reminder.leadMinutes)
            putExtra(EXTRA_REPEAT_WEEKDAYS, reminder.repeatWeekdays)
        }
        val pi = PendingIntent.getBroadcast(
            context,
            reminder.id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        // Uses setAndAllowWhileIdle (zero restricted exact-alarm permissions, Google Play compliant)
        alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, reminder.triggerAtMillis, pi)
    }
}
