package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.models.ScheduleDay
import com.example.data.repository.BusRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class SmilaBusWidgetProvider : AppWidgetProvider() {

    override fun onAppWidgetOptionsChanged(context:Context,appWidgetManager:AppWidgetManager,appWidgetId:Int,newOptions:android.os.Bundle){
        updateWidget(context,appWidgetManager,appWidgetId)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            updateWidget(context, appWidgetManager, appWidgetId)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH_WIDGET) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, SmilaBusWidgetProvider::class.java))
            onUpdate(context, manager, ids)
        }
    }

    companion object {
        const val ACTION_REFRESH_WIDGET = "com.example.widget.ACTION_REFRESH_WIDGET"

        fun requestUpdate(context: Context) {
            try {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, SmilaBusWidgetProvider::class.java))
                if (ids.isNotEmpty()) {
                    for (id in ids) {
                        updateWidget(context, manager, id)
                    }
                }
            } catch (_: Exception) {
                // Ignore if widget manager unavailable in unit tests
            }
        }

        private fun updateWidget(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetId: Int
        ) {
            val repo = BusRepository(context.applicationContext)
            val views = RemoteViews(context.packageName, R.layout.widget_smilabus)
            val nowStr = repo.minToHHMM(repo.getCurrentMinutes())

            views.setTextViewText(R.id.widget_title, "SmilaBusTime • $nowStr")

            // Priority 1: Configured Home or Work stop departures
            val home=repo.getHomeStop()
            val work=repo.getWorkStop()
            val commuterStop=when(repo.prefs.getInt("widget",0)){
                1->home
                2->work
                3->null
                else->if(repo.getCurrentMinutes()>=840)work?:home else home?:work
            }
            val options=appWidgetManager.getAppWidgetOptions(appWidgetId)
            val height=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT,120)
            val width=options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH,250)
            val count=when{height>=210->7;height>=155->4;else->2}
            val color=when(repo.prefs.getInt("widgetColor",0)){1->0xFF050505;2->0xAC102039;else->0xFF10305A}
            views.setInt(R.id.widget_root,"setBackgroundColor",color.toInt())
            views.setTextViewTextSize(R.id.widget_primary_time,android.util.TypedValue.COMPLEX_UNIT_SP,if(repo.prefs.getInt("widgetFont",0)==1)18f else 14f)
            val stopDepartures = if (commuterStop != null) {
                repo.findUpcomingDeparturesForStop(commuterStop, ScheduleDay.TODAY, limit = count)
            } else {
                emptyList()
            }

            if (commuterStop != null && stopDepartures.isNotEmpty()) {
                val first = stopDepartures[0]
                views.setTextViewText(R.id.widget_subtitle, "Зупинка: $commuterStop")
                views.setTextViewText(R.id.widget_bus_badge, "№${first.bus.number}")
                views.setTextViewText(
                    R.id.widget_primary_time,
                    "О ${first.timeFormatted} • ${repo.formatDiffMinutes(first.diffMinutes)}"
                )
                views.setTextViewText(
                    R.id.widget_primary_stop,
                    first.directionName.ifBlank { first.bus.title }
                )

                val second = stopDepartures.getOrNull(1)
                if (second != null) {
                    views.setTextViewText(
                        R.id.widget_secondary_line,
                        "Далі: №${second.bus.number} о ${second.timeFormatted} (${repo.formatDiffMinutes(second.diffMinutes)})"
                    )
                } else {
                    views.setTextViewText(
                        R.id.widget_secondary_line,
                        if (first.isLastTrip) "Увага: це останній рейс сьогодні" else "Натисніть для повного розкладу"
                    )
                }
            } else {
                // Priority 2: Favorite routes (or all routes if no favorites yet)
                val allRoutes = repo.getBusRoutes()
                val favorites = repo.getFavorites()
                val candidates = if (favorites.isNotEmpty()) {
                    allRoutes.filter { favorites.contains(it.number) }
                } else {
                    allRoutes
                }
                val upcoming = candidates.mapNotNull { bus ->
                    repo.findNextDeparture(bus, ScheduleDay.TODAY)?.let { bus to it }
                }.sortedBy { it.second.minutes }

                views.setTextViewText(
                    R.id.widget_subtitle,
                    if (favorites.isNotEmpty()) "Обрані маршрути" else "Найближчий автобус у Смілі"
                )

                val firstPair = upcoming.firstOrNull()
                if (firstPair != null) {
                    val (bus, dep) = firstPair
                    views.setTextViewText(R.id.widget_bus_badge, "№${bus.number}")
                    views.setTextViewText(
                        R.id.widget_primary_time,
                        "О ${dep.timeFormatted} • ${repo.formatDiffMinutes(dep.diffMinutes)}"
                    )
                    views.setTextViewText(R.id.widget_primary_stop, dep.stopName.ifBlank { bus.title })

                    val secondPair = upcoming.getOrNull(1)
                    if (secondPair != null) {
                        views.setTextViewText(
                            R.id.widget_secondary_line,
                            "Далі: №${secondPair.first.number} о ${secondPair.second.timeFormatted} (${repo.formatDiffMinutes(secondPair.second.diffMinutes)})"
                        )
                    } else {
                        views.setTextViewText(
                            R.id.widget_secondary_line,
                            if (dep.isLastTrip) "Останній рейс на сьогодні" else "Натисніть для повного розкладу"
                        )
                    }
                } else {
                    views.setTextViewText(R.id.widget_bus_badge, "🚌")
                    views.setTextViewText(R.id.widget_primary_time, "На сьогодні рейсів немає")
                    views.setTextViewText(R.id.widget_primary_stop, "Відкрийте розклад на завтра")
                    views.setTextViewText(R.id.widget_secondary_line, "Оновіть або оберіть зупинку «Дім»")
                }
            }

            if(commuterStop!=null && stopDepartures.isEmpty()){
                views.setTextViewText(R.id.widget_subtitle,commuterStop)
                views.setTextViewText(R.id.widget_bus_badge,"—")
                views.setTextViewText(R.id.widget_primary_time,"Рух завершено")
                views.setTextViewText(R.id.widget_primary_stop,commuterStop)
                views.setTextViewText(R.id.widget_secondary_line,"Переглянути розклад")
            }
            if(stopDepartures.size>1){
                views.setInt(R.id.widget_secondary_line,"setMaxLines",count-1)
                views.setTextViewText(R.id.widget_secondary_line,stopDepartures.drop(1).joinToString("\n"){"№${it.bus.number}  ${it.timeFormatted}  ${it.directionName}"})
            }
            if(height<110){
                views.setViewVisibility(R.id.widget_header,android.view.View.GONE)
                views.setViewVisibility(R.id.widget_primary_stop,android.view.View.GONE)
                views.setViewVisibility(R.id.widget_secondary_line,android.view.View.GONE)
                views.setViewPadding(R.id.widget_root,5,5,5,5)
                if(width<190 && stopDepartures.isNotEmpty())views.setTextViewText(R.id.widget_primary_time,stopDepartures.first().timeFormatted)
            }
            // Tap widget body -> open app
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPi = PendingIntent.getActivity(
                context,
                appWidgetId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openPi)

            // Tap refresh icon -> refresh widget immediately
            val refreshIntent = Intent(context, SmilaBusWidgetProvider::class.java).apply {
                action = ACTION_REFRESH_WIDGET
            }
            val refreshPi = PendingIntent.getBroadcast(
                context,
                appWidgetId + 10000,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_refresh_btn, refreshPi)

            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }
}
