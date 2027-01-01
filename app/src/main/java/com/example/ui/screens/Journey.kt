package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.models.*
import com.example.data.repository.*
import com.example.ui.components.*
import kotlinx.coroutines.delay

@Composable
fun minuteNow(repo:BusRepository):Int {
    var minute by remember { mutableIntStateOf(repo.getCurrentMinutes()) }
    LaunchedEffect(repo) {
        while(true) {
            delay(60000L-System.currentTimeMillis()%60000L)
            minute=repo.getCurrentMinutes()
        }
    }
    return minute
}

@Composable
fun CalendarButton(day:ScheduleDay,select:(ScheduleDay)->Unit) {
    val context=LocalContext.current
    val date=day.date
    LiquidGlassChip(label=if(day in ScheduleDay.entries)"Дата" else day.label,selected=day !in ScheduleDay.entries,onClick={
        DatePickerDialog(context,{_,y,m,d->select(ScheduleDay(java.time.LocalDate.of(y,m+1,d)))},
            date.year,date.monthValue-1,date.dayOfMonth).apply {
            datePicker.minDate=System.currentTimeMillis()-1000
        }.show()
    })
}

@Composable
fun Choices(options:List<String>,index:Int,choose:(Int)->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical=4.dp),
        horizontalArrangement=Arrangement.spacedBy(6.dp)){
        options.forEachIndexed { i,label->LiquidGlassChip(label=label,selected=i==index,onClick={choose(i)}) }
    }
}

@Composable
fun TimeOptions(repo:BusRepository,mode:Int,at:Int,changes:Int,setMode:(Int)->Unit,
                setTime:(Int)->Unit,setChanges:(Int)->Unit,station:()->Unit) {
    val context=LocalContext.current
    Choices(listOf("Зараз","Виїхати о","Прибути до","Потяг","Останній"),mode){
        setMode(it)
        if(it==3) station()
    }
    if(mode in 1..3) TextButton(onClick={
        TimePickerDialog(context,{_,h,m->setTime(h*60+m)},at/60,at%60,true).show()
    }){ Text(repo.minToHHMM(at)+if(mode==3)" · запас до потяга 30 хв" else " · змінити час") }
    Choices(listOf("Прямі","До 1 пересадки","До 2 пересадок"),changes,setChanges)
}

@Composable
fun PathCard(path:List<Transit.Leg>,repo:BusRepository,open:(BusRoute)->Unit,day:ScheduleDay){
    var current by remember(path){mutableStateOf<MapTrip?>(null)}
    current?.let{pick->
        androidx.compose.ui.window.Dialog(onDismissRequest={current=null},
            properties=androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth=false)){
            Surface(Modifier.fillMaxSize()){MapPage(repo,pick,close={current=null}){current=null}}
        }
    }
    val start=path.first().start
    val end=path.last().end
    val buses=path.map{ leg->repo.getBusRoutes().first{it.number==leg.bus} }
    LiquidGlassCard(contentPadding=PaddingValues(14.dp)){
        Text("${repo.minToHHMM(start)} → ${repo.minToHHMM(end)}   ·   ${repo.formatRide(end-start)}",style=MaterialTheme.typography.titleMedium)
        Text(if(buses.all{it.isUrban}) "За розкладом  ·  ${20*path.size} ₴" else buses.joinToString(" + "){it.fare})
        path.forEachIndexed { i,l ->
            if(i>0) Text("Пересадка на «${l.from}» · ${l.start-path[i-1].end} хв",style=MaterialTheme.typography.labelMedium)
            TextButton(onClick={
                val dirs=repo.directions(buses[i])
                val dir=dirs.indexOfFirst{it.name==l.dir}
                val stop=dirs.getOrNull(dir)?.stops?.firstOrNull{it.name==l.from}
                if(stop!=null)current=MapTrip(buses[i],day,dir,l.start-stop.offsetMin,l.from)
            }){Text("На карті · №${l.bus}")}
            TextButton(onClick={open(buses[i])}){Text("№${l.bus}   ${repo.minToHHMM(l.start)}  ${l.from} → ${l.to}  ${repo.minToHHMM(l.end)}")}
        }
    }
}

@Composable
fun PlaceButtons(repo:BusRepository,stop:String?,pick:(String)->Unit){
    var places by remember { mutableStateOf(org.json.JSONObject(repo.prefs.getString("places","{}")?:"{}")) }
    var editing by remember{mutableStateOf(false)}
    var label by remember{mutableStateOf("")}
    Row(Modifier.horizontalScroll(rememberScrollState())){
        if(stop!=null)TextButton(onClick={editing=true}){Text("+ Моє місце")}
        for(k in places.keys()){
            TextButton(onClick={pick(places.getString(k))}){Text(k)}
            if(stop!=null)TextButton(onClick={
                val changed=org.json.JSONObject(places.toString())
                changed.remove(k)
                places=changed
                repo.prefs.edit().putString("places",places.toString()).apply()
            }){Text("×")}
        }
    }
    if(editing && stop!=null)AlertDialog(onDismissRequest={editing=false},
        title={Text(stop)},text={OutlinedTextField(value=label,onValueChange={label=it.take(28)},label={Text("Назва місця")})},
        confirmButton={TextButton(enabled=label.isNotBlank(),onClick={
            places=org.json.JSONObject(places.toString()).put(label.trim(),stop)
            repo.prefs.edit().putString("places",places.toString()).apply()
            label="";editing=false
        }){Text("Зберегти")}})
}


@Composable
fun maintainDate(day:ScheduleDay,select:(ScheduleDay)->Unit) {
    LaunchedEffect(day){
        while(true){
            if(day.date.isBefore(ScheduleDay.TODAY.date)){select(ScheduleDay.TODAY);break}
            delay(60000L-System.currentTimeMillis()%60000L)
        }
    }
}
