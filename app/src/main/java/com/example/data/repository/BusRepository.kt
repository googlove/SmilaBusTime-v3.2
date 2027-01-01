package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import com.example.data.models.*
import com.example.widget.SmilaBusWidgetProvider
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

class BusRepository(private val context: Context) {

    val prefs: SharedPreferences =
        context.getSharedPreferences("smilabus_prefs", Context.MODE_PRIVATE)

    private val cityRouteIds = setOf(
        "3", "4", "5", "17", "30", "32", "34", "39", "40", "41", "48", "49"
    )

    private val suburbanPrices = mapOf(
        "309" to Pair("30 ₴", null),
        "155" to Pair("30 ₴", null),
        "154" to Pair("від 40 ₴", null),
        "153" to Pair("від 47,5 ₴", "Перевізник: МЕРКУЛОВ В.Л. ФОП"),
        "152" to Pair("від 25 ₴", "Ціна по Смілі: 20 грн"),
        "151" to Pair("від 20 ₴", null),
        "150" to Pair("від 25-30 ₴", "До кінцевої: 30 грн. По Смілі: 20 грн."),
        "141" to Pair("від 25 ₴", null),
        "140" to Pair("від 45 ₴", null),
        "139" to Pair("від 25 ₴", "ч/з с. Холоднянське, М. Смілянка, Тернівка, Попівка. До с. Санжариха: 25 грн. По місту: 20 грн."),
        "137" to Pair("від 30 ₴", null),
        "136" to Pair("від 45 ₴", null),
        "129" to Pair("від 50 ₴", null),
        "126" to Pair("від 82 ₴", "ч/з с. Ротмістрівка, с. Ташлик, с. Самгородок"),
        "123" to Pair("від 50 ₴", "ч/з с. Ротмістрівка"),
        "302" to Pair("до Черкас: 120 ₴", "По Смілі: 20 грн | По Черкасам: 33 грн")
    )

    private var cachedRoutes: List<BusRoute>? = null
    private var cachedInfo: AppInfoData? = null

    fun getBusRoutes(): List<BusRoute> {
        cachedRoutes?.let { return it }
        val routes = mutableListOf<BusRoute>()
        try {
            val array = bundle.getJSONArray("routes")
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                val id = obj.optString("id", "")
                val number = obj.optString("number", id)
                val title = obj.optString("title", "")
                val mapIframeSrc = obj.optString("mapIframeSrc").takeIf { it.isNotEmpty() }

                val routesList = mutableListOf<RouteDirection>()
                val routesArray = obj.optJSONArray("routes")
                if (routesArray != null) {
                    for (r in 0 until routesArray.length()) {
                        val routeObj = routesArray.getJSONObject(r)
                        val dir = routeObj.optString("direction", "")
                        val wd = routeObj.optString("workDays").takeIf { it.isNotEmpty() }

                        val stopsList = mutableListOf<StopTimes>()
                        val stopsArray = routeObj.optJSONArray("stops")
                        if (stopsArray != null) {
                            for (s in 0 until stopsArray.length()) {
                                val sObj = stopsArray.getJSONObject(s)
                                val sName = sObj.optString("name", "")
                                val timesList = mutableListOf<String>()
                                val timesArr = sObj.optJSONArray("times")
                                if (timesArr != null) {
                                    for (t in 0 until timesArr.length()) {
                                        timesList.add(timesArr.getString(t))
                                    }
                                }
                                stopsList.add(StopTimes(sName, timesList))
                            }
                        }
                        routesList.add(RouteDirection(dir, wd, stopsList))
                    }
                }

                var dirRoutesData: DirectionRoutesData? = null
                val dirObj = obj.optJSONObject("directionRoutes")
                if (dirObj != null) {
                    val fObj = dirObj.optJSONObject("forward")
                    val bObj = dirObj.optJSONObject("backward")
                    dirRoutesData = DirectionRoutesData(
                        forward = parseDirectionData(fObj),
                        backward = parseDirectionData(bObj)
                    )
                }

                val isUrban = cityRouteIds.contains(number)
                val (fare, fareNote) = if (isUrban) {
                    Pair("20 ₴", null)
                } else {
                    suburbanPrices[number] ?: Pair("Приміський", null)
                }

                routes.add(
                    BusRoute(
                        id = id,
                        number = number,
                        title = title,
                        color = when { number=="302" -> "#B84A00"; isUrban -> "#0066BA"; else -> "#7147B5" },
                        mapIframeSrc = mapIframeSrc,
                        routes = routesList,
                        directionRoutes = dirRoutesData,
                        isUrban = isUrban,
                        fare = fare,
                        fareNote = fareNote
                    )
                )
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        cachedRoutes = routes
        return routes
    }

    private fun parseDirectionData(obj: JSONObject?): DirectionData? {
        if (obj == null) return null
        val name = obj.optString("name", "")
        val wd = obj.optString("workDays").takeIf { it.isNotEmpty() }
        val depList = mutableListOf<String>()
        val depArr = obj.optJSONArray("departureTimes")
        if (depArr != null) {
            for (i in 0 until depArr.length()) {
                depList.add(depArr.getString(i))
            }
        }
        val stopsList = mutableListOf<DirectionStop>()
        val stopsArr = obj.optJSONArray("stops")
        if (stopsArr != null) {
            for (i in 0 until stopsArr.length()) {
                val sObj = stopsArr.getJSONObject(i)
                stopsList.add(
                    DirectionStop(
                        name = sObj.optString("name", ""),
                        offsetMin = sObj.optInt("offsetMin", 0)
                    )
                )
            }
        }
        return DirectionData(name, wd, depList, stopsList)
    }

    fun getAppInfo(): AppInfoData {
        cachedInfo?.let { return it }
        try {
            val jsonString = context.assets.open("info.json").bufferedReader().use { it.readText() }
            val root = JSONObject(jsonString)

            val gObj = root.getJSONObject("generalInfo")
            val gTitle = gObj.optString("title", "Загальна інформація")
            val faresList = mutableListOf<InfoItem>()
            val faresArr = gObj.optJSONArray("busFares")
            if (faresArr != null) {
                for (i in 0 until faresArr.length()) {
                    val item = faresArr.getJSONObject(i)
                    faresList.add(InfoItem(item.optString("icon", "💰"), item.optString("text", "")))
                }
            }
            val privList = mutableListOf<InfoItem>()
            val privArr = gObj.optJSONArray("privileges")
            if (privArr != null) {
                for (i in 0 until privArr.length()) {
                    val item = privArr.getJSONObject(i)
                    privList.add(InfoItem(item.optString("icon", "🎖️"), item.optString("text", "")))
                }
            }
            val generalInfo = GeneralInfo(gTitle, faresList, privList)

            val pObj = root.getJSONObject("poputka")
            val pTitle = pObj.optString("title", "Попутка")
            val pPrice = pObj.optString("price", "100 грн")
            val routesList = mutableListOf<PoputkaRouteItem>()
            val rArr = pObj.optJSONArray("routes")
            if (rArr != null) {
                for (i in 0 until rArr.length()) {
                    val item = rArr.getJSONObject(i)
                    routesList.add(
                        PoputkaRouteItem(
                            city = item.optString("city", ""),
                            start = item.optString("start", ""),
                            end = item.optString("end", "")
                        )
                    )
                }
            }
            val linksList = mutableListOf<PoputkaLinkItem>()
            val lArr = pObj.optJSONArray("links")
            if (lArr != null) {
                for (i in 0 until lArr.length()) {
                    val item = lArr.getJSONObject(i)
                    linksList.add(
                        PoputkaLinkItem(
                            name = item.optString("name", ""),
                            url = item.optString("url", ""),
                            iconType = if (item.optString("icon").contains("viber")) "viber" else "telegram"
                        )
                    )
                }
            }
            val poputka = PoputkaInfo(pTitle, pPrice, routesList, linksList)
            val info = AppInfoData(generalInfo, poputka)
            cachedInfo = info
            return info
        } catch (e: Exception) {
            e.printStackTrace()
            return AppInfoData(
                GeneralInfo("Загальна інформація", emptyList(), emptyList()),
                PoputkaInfo("Попутка", "100 грн", emptyList(), emptyList())
            )
        }
    }

    // --- Favorites ---
    fun getFavorites(): Set<String> {
        return prefs.getStringSet("favorites", emptySet())?.toSet() ?: emptySet()
    }

    fun isFavorite(busNumber: String): Boolean {
        return getFavorites().contains(busNumber)
    }

    fun toggleFavorite(busNumber: String): Boolean {
        val current = getFavorites().toMutableSet()
        val willBeFav = !current.contains(busNumber)
        if (willBeFav) current.add(busNumber) else current.remove(busNumber)
        prefs.edit().putStringSet("favorites", current).apply()
        SmilaBusWidgetProvider.requestUpdate(context)
        return willBeFav
    }

    // --- Home & Work Commuter Stops ---
    fun getHomeStop(): String? = prefs.getString("home_stop", null)?.takeIf { it.isNotBlank() }

    fun setHomeStop(stop: String?) {
        prefs.edit().putString("home_stop", stop?.trim().orEmpty()).apply()
        SmilaBusWidgetProvider.requestUpdate(context)
    }

    fun getWorkStop(): String? = prefs.getString("work_stop", null)?.takeIf { it.isNotBlank() }

    fun setWorkStop(stop: String?) {
        prefs.edit().putString("work_stop", stop?.trim().orEmpty()).apply()
        SmilaBusWidgetProvider.requestUpdate(context)
    }

    // --- Favorite Stops for Departure Board ---
    fun getFavoriteStops(): Set<String> {
        return prefs.getStringSet("favorite_stops", emptySet())?.toSet() ?: emptySet()
    }

    fun toggleFavoriteStop(stopName: String): Boolean {
        val clean = stopName.trim()
        if (clean.isEmpty()) return false
        val current = getFavoriteStops().toMutableSet()
        val added = !current.contains(clean)
        if (added) current.add(clean) else current.remove(clean)
        prefs.edit().putStringSet("favorite_stops", current).apply()
        return added
    }

    // --- Recent Trip Planner History (last 4 unique trips) ---
    fun getRecentTrips(): List<RecentTrip> {
        val raw = prefs.getString("recent_trips", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val f = o.optString("from", "").trim()
                    val t = o.optString("to", "").trim()
                    if (f.isNotEmpty() && t.isNotEmpty()) {
                        add(RecentTrip(f, t))
                    }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveRecentTrip(fromStop: String, toStop: String) {
        val f = fromStop.trim()
        val t = toStop.trim()
        if (f.isEmpty() || t.isEmpty() || f.equals(t, ignoreCase = true)) return
        val updated = buildList {
            add(RecentTrip(f, t))
            getRecentTrips().forEach { existing ->
                if (!(existing.fromStop.equals(f, true) && existing.toStop.equals(t, true))) {
                    add(existing)
                }
            }
        }.take(4)

        val arr = JSONArray()
        updated.forEach { trip ->
            arr.put(JSONObject().apply {
                put("from", trip.fromStop)
                put("to", trip.toStop)
            })
        }
        prefs.edit().putString("recent_trips", arr.toString()).apply()
    }

    fun clearRecentTrips() {
        prefs.edit().remove("recent_trips").apply()
    }

    // --- Time & Schedule Day helpers ---
    val bundle by lazy { Updates.read(context) }
    fun getCurrentMinutes() = java.time.LocalTime.now(smilaZone).toSecondOfDay() / 60
    fun parseTimeStr(timeStr:String?) = timeStr?.let { Transit.minute(it) }?.takeIf { it>=0 }

    fun extractDayNote(timeStr: String): String? {
        val s = timeStr.trim()
        val openParen = s.indexOf('(')
        val closeParen = s.indexOf(')')
        if (openParen != -1 && closeParen != -1 && closeParen > openParen) {
            return s.substring(openParen + 1, closeParen).trim()
        }
        return null
    }

    fun formatDiffMinutes(diff: Int): String {
        return when {
            diff <= 0 -> "зараз"
            diff < 60 -> "через $diff хв"
            else -> {
                val h = diff / 60
                val m = diff % 60
                if (m == 0) "через $h год" else "через $h год $m хв"
            }
        }
    }

    fun formatRide(min: Int): String {
        val h = min / 60
        val m = min % 60
        return when {
            h == 0 -> "$m хв"
            m == 0 -> "$h год"
            else -> "$h год $m хв"
        }
    }

    fun minToHHMM(minutes: Int): String {
        val m = ((minutes % 1440) + 1440) % 1440
        val h = m / 60
        val min = m % 60
        return String.format(java.util.Locale.ROOT,"%02d:%02d",h,min)
    }

    fun normalizeStop(name:String) = Transit.key(name)
    fun runs(bus:BusRoute, rule:String?, raw:String, day:ScheduleDay, dir:String):Boolean {
        val exceptions=bundle.optJSONArray("exceptions")
        if(exceptions!=null) for(i in 0 until exceptions.length()){
            val x=exceptions.getJSONObject(i)
            if(x.optString("date")==day.name && x.optString("bus")==bus.number &&
                x.optString("direction",dir)==dir && x.optString("time",minToHHMM(Transit.minute(raw)))==minToHHMM(Transit.minute(raw)))
                return x.optBoolean("active",false)
        }
        val days=bundle.optJSONObject("serviceDays")?.optJSONArray("${bus.number}|$dir|$rule|$raw")
        if(days!=null)return (0 until days.length()).any{days.optInt(it)==day.date.dayOfWeek.value}
        return Transit.runs(rule.orEmpty(),raw,day.date)
    }
    fun directions(b:BusRoute)=listOfNotNull(b.directionRoutes?.forward,b.directionRoutes?.backward)
    fun boardingStop(b:BusRoute,name:String,raw:String):String {
        val n=extractDayNote(raw)
        return if(b.number=="129" && name=="Сміла" && n!=null) n else name
    }
    data class Call(val bus:BusRoute,val dir:String,val stop:String,val minute:Int,val note:String?,val origin:Boolean)
    private val cache=linkedMapOf<ScheduleDay,List<Call>>()
    @Synchronized fun calls(day:ScheduleDay):List<Call> = cache.getOrPut(day) {
        if(cache.size>=3)cache.remove(cache.keys.first())
        val result=mutableListOf<Call>()
        for(b in getBusRoutes()){
            val dirs=directions(b)
            for(d in dirs) for(raw in d.departureTimes){
                if(!runs(b,d.workDays,raw,day,d.name)) continue
                val start=parseTimeStr(raw)?:continue
                for((i,s) in d.stops.withIndex()){
                    if(i==d.stops.lastIndex) break
                    result.add(Call(b,d.name,s.name,start+s.offsetMin,extractDayNote(raw),i==0))
                }
            }
            if(dirs.isEmpty()) for(r in b.routes) for(s in r.stops) for(raw in s.times){
                if(!runs(b,r.workDays,raw,day,r.direction)) continue
                result.add(Call(b,r.direction,boardingStop(b,s.name,raw),parseTimeStr(raw)?:continue,extractDayNote(raw),true))
            }
        }
        result.sortedBy{it.minute}
    }
    fun getAllStopNames():List<String> = getBusRoutes().flatMap { b ->
        directions(b).flatMap { d->d.stops.map{it.name} }.ifEmpty {
            b.routes.flatMap { r->r.stops.flatMap{s->s.times.map{boardingStop(b,s.name,it)}} }
        }
    }.distinctBy(::normalizeStop).sorted()
    fun clock(day:ScheduleDay)=if(day==ScheduleDay.TODAY)getCurrentMinutes() else 0
    fun findLastDepartureForDay(bus:BusRoute,day:ScheduleDay=ScheduleDay.TODAY)=
        calls(day).lastOrNull{it.bus.number==bus.number && it.origin}?.minute
    fun findNextDeparture(bus:BusRoute,day:ScheduleDay=ScheduleDay.TODAY):NextDepartureInfo? {
        val now=clock(day)
        val c=calls(day).firstOrNull{it.origin && it.bus.number==bus.number && it.minute>=now}?:return null
        val last=findLastDepartureForDay(bus,day)?:c.minute
        return NextDepartureInfo(c.minute,minToHHMM(c.minute),c.stop,c.minute-now,c.note,c.minute==last,minToHHMM(last),last-now)
    }
    fun findUpcomingDeparturesForStop(stopName:String,day:ScheduleDay=ScheduleDay.TODAY,limit:Int=4):List<StopDepartureItem>{
        val now=clock(day)
        val key=normalizeStop(stopName)
        val list=calls(day).filter{it.minute>=now && normalizeStop(it.stop)==key}.distinctBy{Triple(it.bus.number,it.dir,it.minute)}
        return list.take(limit).map{c->StopDepartureItem(c.bus,c.dir,c.stop,minToHHMM(c.minute),c.minute,c.minute-now,
            list.none{it.bus.number==c.bus.number && it.dir==c.dir && it.minute>c.minute},c.note)}
    }
    fun findBoardEntriesForStop(stopName:String,day:ScheduleDay=ScheduleDay.TODAY):List<StopBoardEntry>{
        val key=normalizeStop(stopName)
        val now=clock(day)
        return calls(day).filter{normalizeStop(it.stop)==key}.groupBy{it.bus.number to it.dir}.values.map{group->
            val c=group.first()
            val times=group.map{it.minute}.distinct().filter{it>=now}
            val m=times.firstOrNull()
            StopBoardEntry(c.bus,c.dir,c.stop,m?.let(::minToHHMM),m,m?.minus(now),times.drop(1).take(3).map(::minToHHMM),times.size==1,group.size)
        }.sortedBy{it.nextMinutes?:Int.MAX_VALUE}
    }
    fun paths(from:String,to:String,day:ScheduleDay,after:Int,before:Int,changes:Int,latest:Boolean,minimum:Int=5):List<List<Transit.Leg>> {
        val engine=Transit()
        for(b in getBusRoutes()) for(d in directions(b)) {
            val times=d.departureTimes.filter{runs(b,d.workDays,it,day,d.name)}.mapNotNull(::parseTimeStr)
            engine.add(b.number,d.name,d.stops.map{it.name}.toTypedArray(),d.stops.map{it.offsetMin}.toIntArray(),times.toIntArray())
        }
        return engine.search(from,to,after,before,changes,latest,minimum)
    }
    // A single departure at each terminus is not proof of the other end's arrival time.
    fun untimed(from:String,to:String,day:ScheduleDay,after:Int):List<Call> {
        val source=normalizeStop(from)
        val dest=normalizeStop(to)
        return calls(day).filter { c->
            directions(c.bus).isEmpty() && c.minute>=after && normalizeStop(c.stop)==source &&
            c.bus.routes.flatMap{it.stops}.any{normalizeStop(it.name)==dest && dest!=source} &&
            !(c.bus.number=="129" && c.stop=="М. Старосілля" && dest!="сміла") &&
            c.note!="до Теклине"
        }
    }
}
