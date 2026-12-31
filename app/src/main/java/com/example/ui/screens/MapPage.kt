package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Intent
import android.location.*
import android.net.Uri
import android.webkit.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.data.models.*
import com.example.data.repository.*
import com.example.ui.components.*
import kotlinx.coroutines.*
import org.json.*
import kotlin.math.*

private fun point(name:String,lat:Double,lon:Double)=Location(name).apply{latitude=lat;longitude=lon}

@SuppressLint("MissingPermission","SetJavaScriptEnabled")
@Composable
fun MapPage(repo:BusRepository,open:(BusRoute)->Unit){
    val context=LocalContext.current
    val routes=remember{repo.getBusRoutes().sortedBy{it.number.toIntOrNull()?:999}}
    var bus by remember{mutableStateOf(routes.first{it.number=="30"})}
    var dir by remember(bus){mutableIntStateOf(0)}
    var online by remember(bus){mutableStateOf(false)}
    val directions=repo.directions(bus)
    val stops=directions.getOrNull(dir)?.stops?.map{it.name}?:bus.routes.flatMap{r->r.stops.flatMap{s->s.times.map{repo.boardingStop(bus,s.name,it)}}}.distinct()
    val minute=minuteNow(repo)
    val manager=context.getSystemService(LocationManager::class.java)!!
    var user by remember{mutableStateOf<Location?>(null)}
    var message by remember{mutableStateOf("")}
    var locating by remember{mutableStateOf(false)}
    var pins by remember{mutableStateOf(repo.prefs.getStringSet("pins",emptySet()).orEmpty().toSet())}
    val locations=remember(pins){
        val list=mutableListOf<Location>()
        val a=repo.bundle.optJSONArray("points")?:JSONArray()
        for(i in 0 until a.length()){
            val x=a.getJSONObject(i)
            list.add(point(x.getString("name"),x.getDouble("lat"),x.getDouble("lon")))
        }
        for(pin in pins){
            val (name,lat,lon)=pin.split("|")
            list.add(point(name,lat.toDouble(),lon.toDouble()))
        }
        list
    }
    val request=rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()){
        if(it.values.any{v->v})locating=true else message="Доступ не надано. Схема працює без геолокації."
    }
    DisposableEffect(locating){
        val listener=object:LocationListener{
            override fun onLocationChanged(l:Location){user=l;locating=false;message="Точність ±${l.accuracy.toInt()} м"}
            override fun onProviderEnabled(provider:String){}
            override fun onProviderDisabled(provider:String){}
            @Deprecated("Legacy") override fun onStatusChanged(provider:String?,status:Int,extras:android.os.Bundle?){}
        }
        if(locating){
            message="Визначаємо місце…"
            for(p in listOf(LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER))
                runCatching{manager.requestLocationUpdates(p,1000L,0f,listener)}
        }
        onDispose{manager.removeUpdates(listener)}
    }
    LaunchedEffect(locating){if(locating){delay(18000);locating=false;message="Немає сигналу. Перевірте геолокацію."}}
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(),contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
        item{
            Text("Карта і зупинки",style=MaterialTheme.typography.headlineSmall)
            LazyRow(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                items(routes){r->LiquidGlassChip(label="№"+r.number,selected=r==bus,onClick={bus=r})}
            }
            TextButton(onClick={open(bus)}){Text("№${bus.number} · ${bus.title}  ›")}
            if(directions.size>1)Choices(listOf("Прямий","Зворотний"),dir){dir=it}
            Row{
                TextButton(onClick={online=!online}){Text(if(online)"Сховати карту" else "Карта Google")}
                TextButton(onClick={request.launch(arrayOf(android.Manifest.permission.ACCESS_COARSE_LOCATION,android.Manifest.permission.ACCESS_FINE_LOCATION))}){Text("Зупинки поруч")}
            }
            if(message.isNotEmpty())Text(message)
            if(online){
                val url=bus.mapIframeSrc.orEmpty()
                if(url.startsWith("https://www.google.com/maps/d/embed?")) key(url){
                    AndroidView(factory={c->WebView(c).apply{
                        settings.javaScriptEnabled=true
                        settings.allowFileAccess=false
                        settings.allowContentAccess=false
                        settings.domStorageEnabled=true
                        webViewClient=object:WebViewClient(){
                            override fun shouldOverrideUrlLoading(view:WebView,request:WebResourceRequest)=
                                request.url.scheme!="https" || request.url.host!="www.google.com"
                        }
                        loadUrl(url)
                    }},modifier=Modifier.fillMaxWidth().height(320.dp),onReset=null,onRelease={it.destroy()},update={})
                }else Text("Карта цього маршруту недоступна")
            }
        }
        val u=user
        if(u!=null){
            if(locations.isEmpty())item{ Text("Координат у базі ще немає. Біля зупинки натисніть «Я тут», щоб зберегти її на телефоні.") }
            items(locations.sortedBy{u.distanceTo(it)}.take(4)){loc->
                val metres=u.distanceTo(loc).roundToInt()
                val walk=ceil(metres/70.0).toInt()
                val dep=remember(minute,loc){repo.findUpcomingDeparturesForStop(loc.provider.orEmpty(),limit=10).firstOrNull{it.diffMinutes>=walk+3}}
                LiquidGlassCard(contentPadding=PaddingValues(12.dp)){
                    Text("${loc.provider} · $metres м по прямій")
                    Text("Орієнтовно від $walk хв пішки + 3 хв запасу")
                    Text(if(dep==null)"Серед найближчих рейсів немає варіанта із запасом" else "№${dep.bus.number} · ${dep.timeFormatted} · ${dep.directionName}")
                    TextButton(onClick={runCatching{context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://www.google.com/maps/dir/?api=1&destination=${loc.latitude},${loc.longitude}&travelmode=walking")))}}){Text("Пішки до зупинки")}
                }
            }
        }
        item{Text(if(directions.isEmpty()) "Відомі пункти відправлення" else directions[dir].name,style=MaterialTheme.typography.titleMedium)}
        itemsIndexed(stops){i,name->
            val next=remember(name,bus,dir,minute){repo.calls(ScheduleDay.TODAY).firstOrNull{
                it.bus.number==bus.number && repo.normalizeStop(it.stop)==repo.normalizeStop(name) && it.minute>=minute &&
                    (directions.isEmpty() || it.dir==directions[dir].name)
            }}
            LiquidGlassCard(contentPadding=PaddingValues(12.dp)){
                Text("${i+1}   $name",style=MaterialTheme.typography.titleSmall)
                Text(if(directions.isNotEmpty() && i==stops.lastIndex)"Кінцева" else if(next==null)"Немає відправлень" else "${repo.minToHHMM(next.minute)} · за розкладом")
                if(u!=null) TextButton(onClick={
                    val exists=pins.any{it.startsWith("$name|")}
                    val remaining=pins.filterNot{it.startsWith("$name|")}.toSet()
                    pins=if(exists)remaining else remaining+"${name}|${u.latitude}|${u.longitude}"
                    repo.prefs.edit().putStringSet("pins",pins).apply()
                }){Text(if(pins.any{it.startsWith("$name|")})"Видалити мою точку" else "Я тут · зберегти точку")}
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
