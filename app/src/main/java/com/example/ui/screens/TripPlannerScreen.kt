package com.example.ui.screens

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.models.BusRoute
import com.example.data.models.ScheduleDay
import com.example.data.models.TripPlanResult
import com.example.data.repository.BusRepository
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassChip
import com.example.ui.components.parseHexColor
import com.example.ui.theme.AlertRose
import com.example.ui.theme.BusBluePrimary
import com.example.ui.theme.LiveEmerald
import com.example.ui.theme.LocalGlassPalette

@Composable
fun TripPlannerScreen(
    repository: BusRepository,
    onSelectBus: (BusRoute) -> Unit,
    isExpandedScreen: Boolean = false,
    contentBottomPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    var fromStop by remember { mutableStateOf("") }
    var toStop by remember { mutableStateOf("") }
    var selectedDay by remember { mutableStateOf(ScheduleDay.TODAY) }
    maintainDate(selectedDay){selectedDay=it}
    var recentTrips by remember { mutableStateOf(repository.getRecentTrips()) }

    val allStops = remember { (repository.getAllStopNames()+"Сміла").distinct().sorted() }
    val popularStops = remember {
        listOf("АС-2", "Центр", "ТЦентр", "РПЗ", "Вул. Волошкова", "Юрова гора", "БК СЕМЗ", "Вокзал")
    }

    var mode by remember { mutableIntStateOf(0) }
    var changes by remember { mutableIntStateOf(2) }
    var minimum by remember { mutableIntStateOf(5) }
    var requireChange by remember { mutableStateOf(false) }
    var at by remember { mutableIntStateOf(960) }
    val minute=minuteNow(repository)
    val now=if(selectedDay==ScheduleDay.TODAY) minute else 0
    val after=if(mode==1) maxOf(at,now) else now
    val before=when(mode){2->at;3->at-30;else->1439}
    var order by remember { mutableIntStateOf(0) }
    val results=remember(fromStop,toStop,selectedDay,after,before,changes,mode,order,minimum,requireChange){
        if(fromStop.isBlank() || toStop.isBlank() || allStops.none{repository.normalizeStop(it)==repository.normalizeStop(fromStop)} || allStops.none{repository.normalizeStop(it)==repository.normalizeStop(toStop)}) emptyList()
        else repository.paths(fromStop,toStop,selectedDay,after,before,changes,mode>=2,minimum)
            .filter{!requireChange || it.size>1}
            .distinctBy{it.map{leg->leg.bus to leg.start}}
            .let{ paths->when{
                mode>=2 -> paths
                order==1 -> paths.sortedBy{it.size}
                order==2 -> paths.sortedBy{it.last().end-it.first().start}
                else -> paths
            } }
    }
    val unknown=remember(fromStop,toStop,selectedDay,after,mode,requireChange){
        if(requireChange || mode in 2..3 || fromStop.isBlank() || toStop.isBlank()) emptyList()
        else repository.untimed(fromStop,toStop,selectedDay,after).let{if(mode==4)it.takeLast(1) else it}
    }

    // Automatically save successful trip pairs to Recent Trips history
    LaunchedEffect(fromStop, toStop, results.size) {
        if ((results.isNotEmpty() || unknown.isNotEmpty()) && fromStop.isNotBlank() && toStop.isNotBlank()) {
            repository.saveRecentTrip(fromStop, toStop)
            recentTrips = repository.getRecentTrips()
        }
    }

    val fromSuggestions = remember(fromStop, allStops) {
        if (fromStop.length < 2) emptyList()
        else allStops.filter { it.contains(fromStop.trim(), ignoreCase = true) && !it.equals(fromStop.trim(), true) }.take(5)
    }

    val toSuggestions = remember(toStop, allStops) {
        if (toStop.length < 2) emptyList()
        else allStops.filter { it.contains(toStop.trim(), ignoreCase = true) && !it.equals(toStop.trim(), true) }.take(5)
    }

    val inputPanel: @Composable (Modifier) -> Unit = { mod ->
        LiquidGlassCard(
            strong = true,
            contentPadding = PaddingValues(18.dp),
            modifier = mod
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = BusBluePrimary.copy(alpha = 0.16f),
                    modifier = Modifier.size(44.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Explore,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Прокласти маршрут",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Оберіть зупинки — покажу найближчий автобус",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            OutlinedTextField(
                value = fromStop,
                onValueChange = { fromStop = it },
                label = { Text("Звідки") },
                placeholder = { Text("Початкова зупинка") },
                leadingIcon = {
                    Surface(
                        shape = CircleShape,
                        color = LiveEmerald,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("A", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                trailingIcon = {
                    if (fromStop.isNotEmpty()) {
                        IconButton(onClick = { fromStop = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Очистити")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tp_from_input")
            )

            if (fromSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                SuggestionList(suggestions = fromSuggestions, onPick = { fromStop = it })
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                IconButton(
                    onClick = {
                        val tmp = fromStop
                        fromStop = toStop
                        toStop = tmp
                    },
                    modifier = Modifier.testTag("tp_swap_btn")
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.SwapVert,
                                contentDescription = "Поміняти місцями",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            OutlinedTextField(
                value = toStop,
                onValueChange = { toStop = it },
                label = { Text("Куди") },
                placeholder = { Text("Кінцева зупинка") },
                leadingIcon = {
                    Surface(
                        shape = CircleShape,
                        color = AlertRose,
                        modifier = Modifier.size(24.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("B", color = Color.White, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                trailingIcon = {
                    if (toStop.isNotEmpty()) {
                        IconButton(onClick = { toStop = "" }) {
                            Icon(Icons.Default.Clear, contentDescription = "Очистити")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tp_to_input")
            )

            if (toSuggestions.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                SuggestionList(suggestions = toSuggestions, onPick = { toStop = it })
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Schedule Day Selector
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tp_day_selector")
            ) {
                item { CalendarButton(selectedDay) { selectedDay=it } }
                items(ScheduleDay.entries) { day ->
                    LiquidGlassChip(
                        label = day.label,
                        selected = selectedDay == day,
                        onClick = { selectedDay = day }
                    )
                }
            }

            TimeOptions(repository,mode,at,changes,{mode=it},{at=it},{changes=it;if(it==0)requireChange=false}){toStop="Ст. Т. Шевченка"}
            if(changes>0){
                Row(verticalAlignment=Alignment.CenterVertically){
                    Checkbox(checked=requireChange,onCheckedChange={requireChange=it})
                    Text("Лише поїздки з пересадкою")
                }
                Text("Мінімальний час на пересадку",style=MaterialTheme.typography.labelMedium)
                Choices(listOf("5 хв","10 хв","15 хв","20 хв"),minimum/5-1){minimum=(it+1)*5}
            }
            if(mode<2)Choices(listOf("Раніше прибуття","Менше оплат","Коротша поїздка"),order){order=it}
            PlaceButtons(repository,null){if(fromStop.isBlank())fromStop=it else toStop=it}
            if (recentTrips.isNotEmpty() && (fromStop.isBlank() || toStop.isBlank())) {
                Spacer(modifier = Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Нещодавні поїздки",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = {
                            repository.clearRecentTrips()
                            recentTrips = emptyList()
                        },
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                    ) {
                        Text("Очистити", style = MaterialTheme.typography.labelSmall)
                    }
                }
                Spacer(modifier = Modifier.height(6.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.testTag("tp_recent_trips_row")
                ) {
                    items(recentTrips) { trip ->
                        LiquidGlassChip(
                            label = "${trip.fromStop} → ${trip.toStop}",
                            selected = fromStop.equals(trip.fromStop, true) && toStop.equals(trip.toStop, true),
                            leadingIcon = Icons.Default.History,
                            onClick = {
                                fromStop = trip.fromStop
                                toStop = trip.toStop
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Text(
                text = "Популярні зупинки",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(popularStops) { stop ->
                    LiquidGlassChip(
                        label = stop,
                        selected = fromStop.equals(stop, true) || toStop.equals(stop, true),
                        onClick = {
                            when {
                                fromStop.isBlank() -> fromStop = stop
                                toStop.isBlank() && !fromStop.equals(stop, true) -> toStop = stop
                                else -> fromStop = stop
                            }
                        }
                    )
                }
            }
        }
    }

    val resultsList: @Composable (Modifier, PaddingValues) -> Unit = { mod, pad ->
        LazyColumn(
            modifier = mod,
            contentPadding = pad,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!isExpandedScreen) {
                item { inputPanel(Modifier.fillMaxWidth()) }
            }

            if (fromStop.isNotBlank() && toStop.isNotBlank()) {
                if(results.isEmpty() && unknown.isEmpty()) item {
                    LiquidGlassCard(contentPadding=PaddingValues(16.dp)){
                        Text("Рейсів за цими умовами не знайдено")
                        Text("Оберіть зупинку з підказок або змініть час. Для частини маршрутів відомий лише час виїзду.")
                    }
                }
                items(if(mode==4) results.take(1) else results.take(30)) { path ->
                    PathCard(path,repository,onSelectBus,selectedDay)
                }
                items(unknown) { c ->
                    LiquidGlassCard(onClick={onSelectBus(c.bus)},contentPadding=PaddingValues(16.dp)){
                        Text("№${c.bus.number} · ${repository.minToHHMM(c.minute)} · ${c.stop}")
                        Text("${c.dir} · Прибуття невідоме")
                    }
                }
            } else if (isExpandedScreen) {
                item {
                    LiquidGlassCard(contentPadding = PaddingValues(24.dp)) {
                        Text(
                            text = "Оберіть точки A та B ліворуч",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = "Пересадки на однойменній зупинці передбачають щонайменше 5 хвилин між рейсами.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }

    if (isExpandedScreen) {
        Row(
            modifier = modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Box(modifier = Modifier.weight(0.95f)) {
                inputPanel(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()))
            }
            resultsList(
                Modifier
                    .weight(1.15f)
                    .fillMaxHeight(),
                PaddingValues(bottom = 20.dp)
            )
        }
    } else {
        resultsList(
            modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars),
            PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = contentBottomPadding.calculateBottomPadding() + 20.dp
            )
        )
    }
}

@Composable
private fun SuggestionList(
    suggestions: List<String>,
    onPick: (String) -> Unit
) {
    val glass = LocalGlassPalette.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = glass.glassSurfaceStrong,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column {
            suggestions.forEachIndexed { idx, s ->
                Text(
                    text = s,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onPick(s) }
                        .padding(horizontal = 14.dp, vertical = 11.dp)
                )
                if (idx < suggestions.lastIndex) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
        }
    }
}

