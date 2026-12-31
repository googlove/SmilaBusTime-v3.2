package com.example.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.repository.*
import com.example.notifications.BusReminderManager
import com.example.ui.components.LiquidGlassCard
import com.example.widget.SmilaBusWidgetProvider
import kotlinx.coroutines.*
import org.json.*

private tailrec fun Context.restartUi(){
    if(this is Activity)recreate() else if(this is ContextWrapper)baseContext.restartUi()
}

@Composable
private fun Option(r:BusRepository,k:String,label:String,initial:Boolean=false){
    var value by remember{mutableStateOf(r.prefs.getBoolean(k,initial))}
    Row(verticalAlignment=Alignment.CenterVertically){
        Text(label,Modifier.weight(1f))
        Switch(checked=value,onCheckedChange={value=it;r.prefs.edit().putBoolean(k,it).apply()})
    }
}

@Composable
private fun Select(r:BusRepository,k:String,label:String,options:List<String>){
    var value by remember{mutableIntStateOf(r.prefs.getInt(k,0))}
    Text(label,style=MaterialTheme.typography.titleSmall)
    Choices(options,value){value=it;r.prefs.edit().putInt(k,it).apply()}
}

@Composable
fun Preferences(repo:BusRepository){
    val c=LocalContext.current
    val scope=rememberCoroutineScope()
    var page by remember{mutableIntStateOf(0)}
    var address by remember{mutableStateOf(Updates.url(c))}
    var result by remember{mutableStateOf("")}
    var reminders by remember{mutableStateOf(BusReminderManager.getSavedReminders(c))}
    val save=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        if(uri!=null)result=runCatching{
            val json=JSONObject().put("favorites",JSONArray(repo.getFavorites())).put("favorite_stops",JSONArray(repo.getFavoriteStops()))
            requireNotNull(c.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(json.toString())}
            "Обране збережено"
        }.getOrDefault("Не вдалося записати файл")
    }
    val load=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)result=runCatching{
            val text=requireNotNull(c.contentResolver.openInputStream(uri)).bufferedReader().use{
                val chars=CharArray(65537)
                var size=0
                while(size<chars.size){val n=it.read(chars,size,chars.size-size);if(n<0)break;size+=n}
                require(size in 1..65536)
                String(chars,0,size)
            }
            val data=JSONObject(text)
            val edit=repo.prefs.edit()
            for(k in listOf("favorites","favorite_stops")){
                val a=data.getJSONArray(k)
                val allowed=if(k=="favorites")repo.getBusRoutes().map{it.number} else repo.getAllStopNames()
                val keys=(0 until a.length()).map{a.getString(it)}.filter{it in allowed}
                edit.putStringSet(k,repo.prefs.getStringSet(k,emptySet()).orEmpty()+keys)
            }
            edit.apply()
            SmilaBusWidgetProvider.requestUpdate(c)
            "Обране об’єднано"
        }.getOrDefault("Некоректний файл")
    }
    LiquidGlassCard(contentPadding=PaddingValues(14.dp)){
        Text("Мій SmilaBusTime",style=MaterialTheme.typography.titleLarge)
        Choices(listOf("Огляд","Екран","Дані","Нагадування","Віджет"),page){page=it;result=""}
        when(page){
            0->{
                Text("Обраних маршрутів · ${repo.getFavorites().size}     Нагадувань · ${reminders.size}")
                Text("Розклад працює офлайн · база №${repo.bundle.optLong("version")}")
            }
            1->{
                Select(repo,"theme","Тема",listOf("Система","Світла","Темна","AMOLED"))
                Select(repo,"font","Текст",listOf("100%","112%","125%"))
                Select(repo,"start","Початкова вкладка",listOf("Маршрути","Табло","Карта","Поїздка","Ще"))
                Option(repo,"contrast","Вищий контраст")
                Option(repo,"dynamic","Кольори Android 12+")
                Option(repo,"compact","Компактні картки",true)
                Option(repo,"hide","Згортати минулі рейси",true)
                Option(repo,"active","Лише активні маршрути")
                Option(repo,"sort","Спочатку найближчі")
                Button(onClick={c.restartUi()}){Text("Застосувати вигляд")}
            }
            2->{
                Option(repo,"sync","Автооновлення",true)
                Option(repo,"wifi","Лише через Wi-Fi")
                OutlinedTextField(value=address,onValueChange={address=it},label={Text("Джерело HTTPS")},modifier=Modifier.fillMaxWidth())
                Text("Використовуйте лише довірене джерело. Зміни застосуються після перезапуску.")
                val last=repo.prefs.getLong("check",0L)
                if(last>0)Text("Перевірено "+java.text.DateFormat.getDateTimeInstance().format(java.util.Date(last)))
                Button(onClick={
                    if(!address.trim().startsWith("https://"))result="Потрібне HTTPS-посилання"
                    else {
                        repo.prefs.edit().putString("feed",address.trim()).apply()
                        Updates.schedule(c)
                        result="Перевіряємо…"
                        scope.launch{
                            val updated=withContext(Dispatchers.IO){runCatching{Updates.refresh(c)}.getOrNull()}
                            result=when(updated){true->"Базу оновлено";false->"Новішої версії немає";null->"Джерело недоступне або дані не пройшли перевірку. Збережено попередній розклад."}
                            if(updated==true)c.restartUi()
                        }
                    }
                }){Text("Зберегти й перевірити")}
                TextButton(onClick={address=Updates.DEFAULT}){Text("Стандартне джерело")}
                Row{
                    TextButton(onClick={save.launch("SmilaBusTime.json")}){Text("Експорт обраного")}
                    TextButton(onClick={load.launch(arrayOf("application/json","text/plain"))}){Text("Імпорт")}
                }
                TextButton(onClick={repo.clearRecentTrips();repo.prefs.edit().remove("pins").apply();result="Історію і власні точки очищено"}){Text("Очистити історію та мої точки")}
            }
            3->{
                if(reminders.isEmpty())Text("Торкніться часу рейсу в розкладі, щоб додати нагадування.")
                for(r in reminders){
                    Text("№${r.busNumber} · ${r.stopName} · ${r.departureTime}")
                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(r.triggerAtMillis)) + if(r.repeatWeekdays)" · будні" else "")
                    TextButton(onClick={BusReminderManager.cancelReminder(c,r.id);reminders=BusReminderManager.getSavedReminders(c)}){Text("Скасувати")}
                }
            }
            4->{
                Select(repo,"widget","Зупинка",listOf("Авто","Дім","Робота","Обрані"))
                Select(repo,"widgetFont","Розмір",listOf("Звичайний","Великий"))
                Select(repo,"widgetColor","Тло",listOf("Синє","Чорне","Напівпрозоре"))
                Text("Змініть розмір віджета на робочому столі. У режимі «Авто» після 14:00 першою буде робота.")
                Button(onClick={SmilaBusWidgetProvider.requestUpdate(c);result="Запит на оновлення надіслано"}){Text("Оновити віджет")}
            }
        }
        if(result.isNotEmpty())Text(result)
    }
}
