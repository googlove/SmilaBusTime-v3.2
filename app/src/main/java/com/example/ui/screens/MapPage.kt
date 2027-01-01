package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.location.*
import android.net.Uri

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

import com.example.data.models.*
import com.example.data.repository.*
import com.example.ui.components.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.*

import org.maplibre.android.geometry.LatLng
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import android.os.SystemClock

data class MapTrip(val bus:BusRoute,val day:ScheduleDay,val direction:Int,val start:Int?,val stop:String?=null)

@SuppressLint("MissingPermission")
@Composable
fun MapPage(repo:BusRepository,initial:MapTrip?=null,close:(()->Unit)?=null,
            remind:((String,String)->Unit)?=null,open:(BusRoute)->Unit){
    val context=LocalContext.current
    val atlas=remember{Atlas(context)}
    val routes=remember{repo.getBusRoutes().sortedBy{it.number.toIntOrNull()?:999}}
    var bus by remember{mutableStateOf(initial?.bus?:routes.firstOrNull{it.number=="32"}?:routes.first())}
    var day by remember{mutableStateOf(initial?.day?:ScheduleDay.TODAY)}
    var dir by remember(bus){mutableIntStateOf(if(bus==initial?.bus)initial.direction else 0)}
    val dirs=repo.directions(bus)
    val data=dirs.getOrNull(dir)
    val endpoints=bus.routes.flatMap{r->r.stops.map{it.name}}.distinct()
    val calls=remember(bus,dir,day){
        repo.calls(day).filter{c-> c.bus.number==bus.number && c.origin &&
            if(data!=null)c.dir==data.name else if(bus.number=="129")
                (c.stop=="М. Старосілля")==(dir==1) else c.stop==endpoints.getOrNull(dir)}
    }
    val preset=initial?.takeIf{it.bus==bus && it.day==day && it.direction==dir}
    var start by remember(bus,dir,day){mutableStateOf(preset?.start?.takeIf{v->calls.any{it.minute==v}}
        ?:calls.firstOrNull{it.minute>=repo.clock(day)}?.minute?:calls.firstOrNull()?.minute)}
    val trip=calls.firstOrNull{it.minute==start}
    val via=trip?.note.orEmpty().contains("Плоске",true)
    var short by remember(bus,dir,start,day){mutableStateOf(false)}
    val shape=remember(bus,dir,short){atlas.shape(bus.number+if(short)"s" else "",dir)}
    val pins=shape?.stops.orEmpty()
    val times=pins.mapIndexed{i,p->
        val offset=data?.stops?.firstOrNull{it.name==p.name}?.offsetMin
        when{
            trip==null->""
            data==null && i==0 && p.name==trip.stop->repo.minToHHMM(trip.minute)
            offset!=null && !short->repo.minToHHMM(trip.minute+offset)
            short && i==0->repo.minToHHMM(trip.minute)
            else->""
        }
    }
    var chosen by remember(shape,day,start){mutableIntStateOf(pins.indexOfFirst{it.name==preset?.stop && preset.start==start})}
    var focus by remember(shape){mutableStateOf<LatLng?>(null)}
    var revision by remember{mutableIntStateOf(0)}
    var message by remember{mutableStateOf("")}
    var user by remember{mutableStateOf<Location?>(null)}
    var locating by remember{mutableStateOf(false)}
    var findStop by remember{mutableStateOf(false)}
    var saved by remember{mutableStateOf(repo.prefs.getStringSet("pins",emptySet()).orEmpty().toSet())}
    val places=remember(saved){
        val list=mutableListOf<Pin>()
        for(entry in saved)runCatching{val (n,y,x)=entry.split("|");list.add(Pin(n,LatLng(y.toDouble(),x.toDouble())))}
        val a=repo.bundle.optJSONArray("points")?:JSONArray()
        for(i in 0 until a.length())a.getJSONObject(i).run{list.add(Pin(getString("name"),LatLng(getDouble("lat"),getDouble("lon"))))}
        list+atlas.nearby
    }
    val nearest=remember(user,places){
        user?.let{l->places.map{p->val dist=FloatArray(1)
            Location.distanceBetween(l.latitude,l.longitude,p.pos.latitude,p.pos.longitude,dist)
            p to dist[0].roundToInt()}.sortedBy{it.second}.take(4)}.orEmpty()
    }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(it.values.any{v->v}){user=null;locating=true}else message="Доступ не надано. Карта доступна без геолокації."
    }
    fun locate(stop:Boolean){
        findStop=stop
        request.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,android.Manifest.permission.ACCESS_FINE_LOCATION))
    }
    val manager=context.getSystemService(LocationManager::class.java)!!
    DisposableEffect(locating){
        val listener=object:LocationListener{
            override fun onLocationChanged(l:Location){
                if(!locating || !l.hasAccuracy() || SystemClock.elapsedRealtimeNanos()-l.elapsedRealtimeNanos>30_000_000_000L)return
                if(l.accuracy>(user?.accuracy?:Float.MAX_VALUE))return
                user=l;focus=LatLng(l.latitude,l.longitude);revision++
                message="Точність ±${l.accuracy.roundToInt()} м"
                if(l.accuracy<=25f)locating=false
            }
            override fun onProviderEnabled(provider:String){}
            override fun onProviderDisabled(provider:String){}
            @Deprecated("Legacy") override fun onStatusChanged(provider:String?,status:Int,extras:android.os.Bundle?){}
        }
        if(locating){
            message="Визначаємо місце…"
            for(p in listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER))
                runCatching{if(manager.isProviderEnabled(p))manager.requestLocationUpdates(p,1000L,0f,listener)}
        }
        onDispose{runCatching{manager.removeUpdates(listener)}}
    }
    LaunchedEffect(locating){if(locating){delay(18000);locating=false;if(user==null)message="Немає сигналу. Перевірте геолокацію."}}
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val tint=if(dir==0)Color(0xff1969cc) else Color(0xffcf591b)
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding(),state=list,
        contentPadding=PaddingValues(12.dp,6.dp,12.dp,110.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
        item{
            Row(verticalAlignment=Alignment.CenterVertically){
                if(close!=null)TextButton(onClick=close){Text("‹ Назад")}
                Text("Карта · №${bus.number}",style=MaterialTheme.typography.titleLarge,modifier=Modifier.weight(1f))
                if(close==null)TextButton(onClick={open(bus)}){Text("Розклад")}
            }
            if(initial==null) LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(routes){r->LiquidGlassChip(label="№"+r.number,selected=r==bus,onClick={bus=r})}
            }
            Text(bus.title,style=MaterialTheme.typography.titleSmall)
            Choices(listOf("🔵 Туди","🟠 Назад"),dir){dir=it}
            Text("${pins.firstOrNull()?.name.orEmpty()} → ${pins.lastOrNull()?.name.orEmpty()}",color=tint)
            Row(verticalAlignment=Alignment.CenterVertically){
                if(initial==null){
                    TextButton(onClick={day=ScheduleDay.TODAY}){Text("Сьогодні")}
                    CalendarButton(day){day=it}
                }
                Text(" ${day.label} · ${trip?.stop.orEmpty()} ${trip?.note.orEmpty()}",style=MaterialTheme.typography.labelMedium)
            }
            if(calls.isEmpty())Text("На цю дату відправлень немає")
            else key(bus.number,dir,day){
                val row=rememberLazyListState(calls.indexOf(trip).coerceAtLeast(0))
                LazyRow(state=row,horizontalArrangement=Arrangement.spacedBy(6.dp)){
                    items(calls){c->LiquidGlassChip(label=repo.minToHHMM(c.minute),selected=c==trip,onClick={start=c.minute;focus=null;revision++})}
                }
            }
        }
        item{
            if(shape!=null) RouteMap(Scene(shape,dir==1,times,chosen,user,focus,revision,
                nearest.firstOrNull()?.takeIf{findStop && it.second<=1000}?.first),
                Modifier.fillMaxWidth().height(326.dp)){chosen=it}
            else Text("Схема відсутня для цієї лінії")
            Text("© OpenFreeMap · OpenMapTiles · © OpenStreetMap contributors",style=MaterialTheme.typography.labelSmall)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(enabled=!locating,onClick={locate(false)}){Text("Де я?")}
                TextButton(enabled=!locating,onClick={locate(true)}){Text("Яка зупинка?")}
                TextButton(onClick={focus=null;revision++}){Text("Весь шлях")}
            }
            if(message.isNotEmpty())Text(message)
            if(findStop && user!=null){
                val closest=nearest.firstOrNull()
                if(closest==null || closest.second>1000)Text("У межах 1 км немає відомих зупинок.")
                else Text((if(closest.second<45 && user!!.accuracy<=35)"Ймовірно, ви біля зупинки" else "Найближча відома зупинка")+
                    " «${closest.first.name}» · ${closest.second} м. Звірте бік дороги.")
            }
            pins.getOrNull(chosen)?.let{p->
                Text("${chosen+1}. ${p.name}   ${times[chosen]}",style=MaterialTheme.typography.titleMedium)
                if(remind!=null && data!=null && times[chosen].isNotBlank() && chosen<pins.lastIndex &&
                    (day!=ScheduleDay.TODAY || (repo.parseTimeStr(times[chosen])?:-1)>=repo.clock(day)))
                    TextButton(onClick={remind(p.name,times[chosen])}){Text("Нагадати про рейс")}
            }
            if(remind!=null && data==null && trip!=null && trip.minute>=repo.clock(day))
                TextButton(onClick={remind(trip.stop,repo.minToHHMM(trip.minute))}){Text("Нагадати · ${trip.stop}")}
            if(bus.number=="32"){
                Text(if(via)"За розкладом через Плоске. Інтервал Плоске — лікарня потребує уточнення." else "Заїзд у Плоске для цього рейсу не підтверджено. Схема орієнтовна.")
                if(!via && trip!=null)Choices(listOf("Усі зупинки з бази","Оцінка без заїзду"),if(short)1 else 0){short=it==1}
            }
            if(bus.number in setOf("309","135","129"))Text("Схема й пункти відправлення можуть відрізнятися. Звірте місце посадки з перевізником.")
            Text(if(data==null || short)"Є лише час відправлення. Проміжний час невідомий." else
                "Час розрахований за розкладом, без актуальних затримок.")
            Text("Лінії та місця зупинок орієнтовні. Натисніть точку або виберіть зупинку нижче.",style=MaterialTheme.typography.bodySmall)
            bus.mapIframeSrc?.takeIf{it.startsWith("https://www.google.com/maps/d/")}?.let{url->
                TextButton(onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}}){Text("Оригінальна схема Google")}
            }
        }
        if(findStop)items(nearest.filter{it.second<=1000}){(p,metres)->
            val walk=ceil(metres/70.0).toInt()
            val departure=remember(p,metres){repo.findUpcomingDeparturesForStop(p.name,limit=10).firstOrNull{it.diffMinutes>=walk+3}}
            LiquidGlassCard(contentPadding=PaddingValues(10.dp)){
                Text("${p.name} · $metres м по прямій · від $walk хв")
                if(departure!=null)Text("№${departure.bus.number} · ${departure.timeFormatted} · ${departure.directionName}")
                TextButton(onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${p.pos.latitude},${p.pos.longitude}&travelmode=walking")))}}){Text("Пішки до зупинки")}
            }
        }
        itemsIndexed(pins){i,p->
            LiquidGlassCard(modifier=Modifier.clickable{chosen=i;focus=p.pos;revision++;scope.launch{list.animateScrollToItem(1)}},
                contentPadding=PaddingValues(12.dp)){
                Row{Text("${i+1}. ${p.name}",Modifier.weight(1f));Text(times[i],color=tint)}
                user?.let{u->TextButton(onClick={
                    val rest=saved.filterNot{it.startsWith("${p.name}|")}.toSet()
                    saved=if(rest.size<saved.size)rest else rest+"${p.name}|${u.latitude}|${u.longitude}"
                    repo.prefs.edit().putStringSet("pins",saved).apply()
                }){Text(if(saved.any{it.startsWith("${p.name}|")})"Видалити мою точку" else "Я тут · зберегти точку")}}
            }
        }
    }
}

@Composable
fun ServicePanel(repo:BusRepository,bus:BusRoute) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val alerts=repo.bundle.optJSONArray("alerts")?:JSONArray()
    var subs by remember{mutableStateOf(repo.prefs.getStringSet("subscriptions",emptySet()).orEmpty().toSet())}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){}
    val api=Updates.url(context).takeIf{it.endsWith("/feed") }?.removeSuffix("/feed")
    var expanded by remember(bus){mutableStateOf(false)}
    var status by remember(bus){mutableStateOf("")}
    var live by remember(bus){mutableStateOf(JSONObject())}
    LaunchedEffect(api,bus,expanded){
        if(expanded && api!=null)while(true){
            live=withContext(Dispatchers.IO){runCatching{Updates.http("$api/live?bus=${bus.number}")}.getOrDefault(JSONObject())}
            delay(30000)
        }
    }
    Column {
        for(i in 0 until alerts.length()){
            val a=alerts.getJSONObject(i)
            if(a.optString("bus") in listOf("",bus.number) && a.optLong("until",Long.MAX_VALUE)>System.currentTimeMillis())
                Text("Зміни · "+a.optString("text"),color=MaterialTheme.colorScheme.error)
        }
        Row {
            TextButton(onClick={
                if(bus.number !in subs && android.os.Build.VERSION.SDK_INT>=33)permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
                subs=if(bus.number in subs)subs-bus.number else subs+bus.number
                repo.prefs.edit().putStringSet("subscriptions",subs).apply()
            }){Text(if(bus.number in subs)"Відписатися" else "Сповіщати про зміни")}
            if(api!=null)TextButton(onClick={expanded=!expanded}){Text("Рух онлайн")}
        }
        if(expanded && api!=null){
            val gps=live.optJSONObject("gps")
            if(gps!=null)TextButton(onClick={
                val url="https://www.google.com/maps/search/?api=1&query=${gps.getDouble("lat")},${gps.getDouble("lon")}"
                runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
            }){Text("GPS · ${gps.optString("direction")} · ${gps.optInt("age")} с тому · карта")}
            else Text("Немає свіжих даних GPS")
            val counts=live.optJSONObject("counts")?:JSONObject()
            Text("Повідомлення пасажирів за останні 15 хв")
            for(k in counts.keys())Text("$k · ${counts.optInt(k)}")
            LazyRow{items(listOf("Прибув","Їду","Затримка","Не приїхав","Переповнений","Поломка")){kind->
                TextButton(onClick={scope.launch{
                    status=withContext(Dispatchers.IO){runCatching{
                        Updates.http("$api/report",JSONObject().put("bus",bus.number).put("kind",kind))
                        "Прийнято"
                    }.getOrDefault("Не надіслано. Спробуйте пізніше.")}
                }}){Text(kind)}
            }}
            Text(status)
        }
    }
}
