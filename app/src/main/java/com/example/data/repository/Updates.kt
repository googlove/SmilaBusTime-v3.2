package com.example.data.repository

import android.app.job.*
import android.content.*
import android.util.AtomicFile
import org.json.*
import java.net.URL
import java.io.File
import javax.net.ssl.HttpsURLConnection
import com.example.notifications.BusReminderManager
import com.example.widget.SmilaBusWidgetProvider
import kotlin.concurrent.thread

object Updates {
    const val DEFAULT="https://raw.githubusercontent.com/googlove/SmilaBusTime-Android/main/database/feed.json"
    private fun file(c:Context)=AtomicFile(File(c.filesDir,"timetable.json"))
    private fun prefs(c:Context)=c.getSharedPreferences("smilabus_prefs",0)
    fun url(c:Context)=prefs(c).getString("feed",DEFAULT)?:DEFAULT
    @Synchronized fun read(c:Context):JSONObject {
        val cached=runCatching { JSONObject(String(file(c).readFully(),Charsets.UTF_8)) }.getOrElse {
            JSONObject().put("version",1).put("routes",JSONArray(c.assets.open("data.json").bufferedReader().use{it.readText()}))
        }
        // Repair only the known v3.3 stop list. Retain the feed's departures and exceptions.
        val routes=cached.getJSONArray("routes")
        for(i in 0 until routes.length()){
            val bus=routes.getJSONObject(i)
            if(bus.optString("number")!="4") continue
            val dirs=bus.optJSONObject("directionRoutes")?:continue
            val stops=dirs.optJSONObject("forward")?.optJSONArray("stops")?:continue
            if(stops.length()!=14 || stops.optJSONObject(8)?.optString("name")!="АТБ" ||
                stops.optJSONObject(12)?.optString("name")!="Переїзд") continue
            val builtIn=JSONArray(c.assets.open("data.json").bufferedReader().use{it.readText()})
            val corrected=(0 until builtIn.length()).map{builtIn.getJSONObject(it)}
                .first{it.getString("number")=="4"}.getJSONObject("directionRoutes")
            for(key in listOf("forward","backward")){
                dirs.optJSONObject(key)?.put("stops",corrected.getJSONObject(key).getJSONArray("stops"))
            }
        }
        return cached
    }
    fun http(url:String,post:JSONObject?=null):JSONObject {
        val u=URL(url)
        require(u.protocol=="https" && u.userInfo==null)
        val conn=u.openConnection() as HttpsURLConnection
        try {
            conn.connectTimeout=7500
            conn.readTimeout=10000
            conn.instanceFollowRedirects=false
            if(post!=null){
                conn.doOutput=true
                conn.setRequestProperty("Content-Type","application/json")
                conn.outputStream.use{it.write(post.toString().toByteArray())}
            }
            require(conn.responseCode==200)
            val buf=java.io.ByteArrayOutputStream()
            conn.inputStream.use{stream->
                val block=ByteArray(8192)
                while(true){
                    val n=stream.read(block)
                    if(n<0)break
                    require(buf.size()+n<=2_000_000)
                    buf.write(block,0,n)
                }
            }
            return JSONObject(buf.toString("UTF-8"))
        } finally {conn.disconnect()}
    }
    private fun validate(data:JSONObject,old:JSONObject) {
        val ids=mutableSetOf<String>()
        val routes=data.getJSONArray("routes")
        fun validateTimes(a:JSONArray){
            require(a.length() in 1..500)
            for(j in 0 until a.length()) require(Transit.minute(a.getString(j))>=0)
        }
        for(i in 0 until routes.length()){
            val b=routes.getJSONObject(i)
            require(b.getString("number").matches(Regex("[0-9]{1,5}")) && ids.add(b.getString("number")))
            require(b.getString("title").isNotBlank())
            require(b.optString("mapIframeSrc").let{it.isBlank() || it.startsWith("https://www.google.com/maps/")})
            fun check(r:JSONObject,offsets:Boolean){
                val stops=r.getJSONArray("stops")
                require(stops.length() in 1..150)
                val days=r.getString("workDays")
                require((0L..6L).any{Transit.runs(days,"06:00",java.time.LocalDate.now().plusDays(it))})
                if(offsets)validateTimes(r.getJSONArray("departureTimes"))
                var previous=0
                for(j in 0 until stops.length()){
                    val s=stops.getJSONObject(j)
                    require(s.getString("name").isNotBlank())
                    if(offsets){
                        val offset=s.getInt("offsetMin")
                        require(offset in previous..600)
                        previous=offset
                    }else validateTimes(s.getJSONArray("times"))
                }
            }
            val r=b.getJSONArray("routes")
            require(r.length()>0)
            for(j in 0 until r.length())check(r.getJSONObject(j),false)
            b.optJSONObject("directionRoutes")?.let{check(it.getJSONObject("forward"),true);check(it.getJSONObject("backward"),true)}
        }
        data.optJSONObject("serviceDays")?.let { calendars->
            for(k in calendars.keys()){
                val days=calendars.getJSONArray(k)
                require(days.length()<=7)
                for(i in 0 until days.length())require(days.getInt(i) in 1..7)
            }
        }
        val prior=old.getJSONArray("routes")
        for(i in 0 until prior.length())require(prior.getJSONObject(i).getString("number") in ids)
        for(k in listOf("exceptions","alerts","points")){
            val a=data.optJSONArray(k)?:continue
            for(i in 0 until a.length()){
                val x=a.getJSONObject(i)
                when(k){
                    "points"->require(x.getDouble("lat") in -90.0..90.0 && x.getDouble("lon") in -180.0..180.0 && x.getString("name").isNotBlank())
                    "exceptions"->{java.time.LocalDate.parse(x.getString("date"));require(x.getString("bus") in ids)}
                    else->require(x.getString("text").isNotBlank())
                }
            }
        }
    }
    @Synchronized private fun install(c:Context,data:JSONObject):Boolean {
        val old=read(c)
        if(data.getLong("version")<=old.getLong("version"))return false
        validate(data,old)
        val f=file(c)
        val stream=f.startWrite()
        try {stream.write(data.toString().toByteArray());f.finishWrite(stream)}
        catch(e:Exception){f.failWrite(stream);throw e}
        return true
    }
    fun refresh(c:Context):Boolean {
        val settings=prefs(c)
        if(settings.getBoolean("wifi",false)){
            val cm=c.getSystemService(android.net.ConnectivityManager::class.java)!!
            require(cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)==true)
        }
        val data=http(url(c))
        val updated=install(c,data)
        settings.edit().putLong("check",System.currentTimeMillis()).apply()
        if(updated){
            SmilaBusWidgetProvider.requestUpdate(c)
            BusReminderManager.restore(c)
            val subs=settings.getStringSet("subscriptions",emptySet()).orEmpty()
            val alerts=data.optJSONArray("alerts")?:return true
            for(i in 0 until alerts.length()){
                val a=alerts.getJSONObject(i)
                if(a.optString("bus") !in subs || a.optLong("until",Long.MAX_VALUE)<System.currentTimeMillis())continue
                val seen="alert_"+a.toString().hashCode()
                if(settings.getBoolean(seen,false))continue
                BusReminderManager.ensureNotificationChannel(c)
                val n=android.app.Notification.Builder(c,BusReminderManager.CHANNEL_ID)
                    .setSmallIcon(com.example.R.mipmap.ic_launcher).setContentTitle("Зміни · №"+a.optString("bus"))
                    .setContentText(a.optString("text")).setAutoCancel(true).build()
                runCatching { c.getSystemService(android.app.NotificationManager::class.java)!!.notify(900+i,n);settings.edit().putBoolean(seen,true).apply() }
            }
        }
        return updated
    }
    fun schedule(c:Context){
        val js=c.getSystemService(JobScheduler::class.java)!!
        if(!prefs(c).getBoolean("sync",true)){js.cancel(302);return}
        val job=JobInfo.Builder(302,ComponentName(c,SyncJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(3600000L).setPersisted(true).build()
        if(js.getPendingJob(302)==null)js.schedule(job)
    }
}
class SyncJob:JobService(){
    override fun onStartJob(params:JobParameters):Boolean {
        thread {runCatching{Updates.refresh(applicationContext)};jobFinished(params,false)}
        return true
    }
    override fun onStopJob(params:JobParameters)=false
}
class Restore:BroadcastReceiver(){
    override fun onReceive(context:Context,intent:Intent){
        val pending=goAsync()
        thread {try{BusReminderManager.restore(context)}finally{pending.finish()}}
    }
}
