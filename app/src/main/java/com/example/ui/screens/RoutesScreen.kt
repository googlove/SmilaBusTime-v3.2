package com.example.ui.screens

import androidx.compose.material.icons.filled.Menu
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsBus
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VolunteerActivism
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.models.BusRoute
import com.example.data.repository.BusRepository
import com.example.ui.components.BusCard
import com.example.ui.components.CommuterStopCard
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassChip
import com.example.ui.theme.AccentGold
import com.example.ui.theme.BusBluePrimary
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.*

enum class RouteFilter {
    ALL, URBAN, SUBURBAN, FAVORITES
}

@Composable
fun RoutesScreen(
    navigate:(MainTab)->Unit,
    repository: BusRepository,
    isDarkTheme: Boolean,
    onToggleTheme: () -> Unit,
    onSelectBus: (BusRoute) -> Unit,
    selectedBusNumber: String? = null,
    gridColumns: Int = 1,
    showThemeButtonInHeader: Boolean = true,
    contentBottomPadding: PaddingValues = PaddingValues(0.dp),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(RouteFilter.ALL) }
    var favorites by remember { mutableStateOf(repository.getFavorites()) }
    var currentTimeStr by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val sdf = SimpleDateFormat("HH:mm", Locale.ROOT).apply{timeZone=TimeZone.getTimeZone(com.example.data.models.smilaZone)}
        while (true) {
            currentTimeStr = sdf.format(Date())
            delay(1000)
        }
    }

    val allRoutes = remember { repository.getBusRoutes() }

    var commuter by remember { mutableStateOf(repository.getHomeStop()!=null || repository.getWorkStop()!=null) }
    val compact=repository.prefs.getBoolean("compact",true)
    val filteredRoutes = remember(searchQuery, selectedFilter, favorites, allRoutes,currentTimeStr) {
        val minutes=allRoutes.associateWith{repository.findNextDeparture(it)?.minutes}
        val q = searchQuery.trim().lowercase()
        val numQuery = q.removePrefix("№").removePrefix("#").trim()
        allRoutes.filter { bus ->
            val matchesFilter = when (selectedFilter) {
                RouteFilter.ALL -> true
                RouteFilter.URBAN -> bus.isUrban
                RouteFilter.SUBURBAN -> !bus.isUrban
                RouteFilter.FAVORITES -> favorites.contains(bus.number)
            }

            val matchesSearch = if (q.isEmpty()) true else {
                (numQuery.isNotEmpty() && (bus.number.lowercase() == numQuery || bus.number.lowercase().contains(numQuery))) ||
                    bus.title.lowercase().contains(q) ||
                    bus.routes.any { r ->
                        r.direction.lowercase().contains(q) ||
                            r.stops.any { it.name.lowercase().contains(q) }
                    } ||
                    (bus.directionRoutes?.forward?.let { f ->
                        f.name.lowercase().contains(q) || f.stops.any { it.name.lowercase().contains(q) }
                    } == true) ||
                    (bus.directionRoutes?.backward?.let { b ->
                        b.name.lowercase().contains(q) || b.stops.any { it.name.lowercase().contains(q) }
                    } == true)
            }

            matchesFilter && matchesSearch && (!repository.prefs.getBoolean("active",false) || minutes[bus]!=null)
        }.sortedWith { a, b ->
            val aFav = favorites.contains(a.number)
            val bFav = favorites.contains(b.number)
            if (aFav && !bFav) -1
            else if (!aFav && bFav) 1
            else if(repository.prefs.getBoolean("sort",false)) (minutes[a]?:1440).compareTo(minutes[b]?:1440)
            else {
                val aNum = a.number.toIntOrNull()
                val bNum = b.number.toIntOrNull()
                if (aNum != null && bNum != null) aNum.compareTo(bNum)
                else a.number.compareTo(b.number)
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        // Liquid Glass Header + Search + Horizontally Scrollable Filter Chips
        LiquidGlassCard(
            strong = true,
            shape = RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                var menu by remember { mutableStateOf(false) }
                Box {
                    IconButton(onClick={menu=true}){Icon(Icons.Default.Menu,"Відкрити меню")}
                    DropdownMenu(expanded=menu,onDismissRequest={menu=false}){
                        listOf("Карта маршрутів" to MainTab.MAP,"Пошук з пересадками" to MainTab.PLANNER,
                            "Табло зупинок" to MainTab.BOARD,"Налаштування" to MainTab.INFO).forEach{(label,tab)->
                            DropdownMenuItem(text={Text(label)},onClick={menu=false;navigate(tab)})
                        }
                    }
                }
                Text(
                    text = "SmilaBusTime",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )

                if (currentTimeStr.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                    ) {
                        Text(
                            text = currentTimeStr,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }

                if (showThemeButtonInHeader) {
                    IconButton(
                        onClick = onToggleTheme,
                        modifier = Modifier.testTag("theme_toggle_btn")
                    ) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = "Змінити тему",
                            tint = if (isDarkTheme) AccentGold else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "Номер (3, 302) або зупинка…",
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Пошук",
                        tint = if (searchQuery.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(
                            onClick = { searchQuery = "" },
                            modifier = Modifier.testTag("search_clear_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Clear,
                                contentDescription = "Очистити пошук"
                            )
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.50f),
                    focusedBorderColor = BusBluePrimary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("search_input")
            )

            if (searchQuery.isNotBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val count = filteredRoutes.size
                    val suffix = when {
                        count % 10 == 1 && count % 100 != 11 -> ""
                        count % 10 in 2..4 && count % 100 !in 12..14 -> "и"
                        else -> "ів"
                    }
                    Text(
                        text = "Знайдено: $count маршрут$suffix",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = { searchQuery = "" },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                    ) {
                        Text("Скинути", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Horizontally scrollable Liquid Glass Filter Chips (NEVER squeeze or overflow)
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("filter_chips_row"),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    LiquidGlassChip(
                        label = "Усі (${allRoutes.size})",
                        selected = selectedFilter == RouteFilter.ALL,
                        onClick = { selectedFilter = RouteFilter.ALL },
                        modifier = Modifier.testTag("filter_all")
                    )
                }
                item {
                    LiquidGlassChip(
                        label = "Міські",
                        selected = selectedFilter == RouteFilter.URBAN,
                        onClick = { selectedFilter = RouteFilter.URBAN },
                        modifier = Modifier.testTag("filter_urban")
                    )
                }
                item {
                    LiquidGlassChip(
                        label = "Приміські",
                        selected = selectedFilter == RouteFilter.SUBURBAN,
                        onClick = { selectedFilter = RouteFilter.SUBURBAN },
                        modifier = Modifier.testTag("filter_suburban")
                    )
                }
                item {
                    LiquidGlassChip(
                        label = "Обрані (${favorites.size})",
                        selected = selectedFilter == RouteFilter.FAVORITES,
                        leadingIcon = Icons.Default.Star,
                        onClick = { selectedFilter = RouteFilter.FAVORITES },
                        modifier = Modifier.testTag("filter_favorites")
                    )
                }
            }
        }

        // Routes Grid/List with generous rhythm and bottom safe padding for floating bar
        LazyVerticalGrid(
            columns = GridCells.Fixed(gridColumns.coerceAtLeast(1)),
            modifier = Modifier
                .fillMaxSize()
                .testTag("routes_list"),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 12.dp,
                bottom = contentBottomPadding.calculateBottomPadding() + 18.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Commuter Home <-> Work Quick Stop Card
            if (searchQuery.isBlank()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Column {
                    TextButton(onClick={commuter=!commuter}){Text(if(commuter)"Дім і робота  ▴" else "Дім і робота  ▾")}
                    if(commuter) CommuterStopCard(
                        repository = repository,
                        currentTimeKey = currentTimeStr,
                        onSelectBus = onSelectBus
                    )
                    }
                }
            }

            if (filteredRoutes.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    LiquidGlassCard(
                        contentPadding = PaddingValues(28.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = "Маршрутів не знайдено",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Спробуйте змінити фільтр або пошуковий запит",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(filteredRoutes, key = { it.number }) { bus ->
                    val nextDep = remember(bus, currentTimeStr) {
                        repository.findNextDeparture(bus)
                    }
                    val isFav = favorites.contains(bus.number)

                    if(compact) LiquidGlassCard(onClick={onSelectBus(bus)}, contentPadding=PaddingValues(10.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            Surface(color=com.example.ui.components.parseHexColor(bus.color),shape=RoundedCornerShape(14.dp)){
                                Text("№${bus.number}",color=Color.White,modifier=Modifier.padding(9.dp),fontWeight=FontWeight.Bold)
                            }
                            Column(Modifier.weight(1f).padding(horizontal=9.dp)){
                                Text(bus.title,style=MaterialTheme.typography.titleSmall,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text(if(nextDep==null)"Сьогодні рейсів більше немає" else
                                    "${nextDep.timeFormatted} · ${repository.formatDiffMinutes(nextDep.diffMinutes)} · ${nextDep.stopName}",
                                    style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.primary)
                                Text((if(bus.isUrban)"Міський" else "Приміський")+" · "+bus.fare,style=MaterialTheme.typography.labelSmall)
                            }
                            IconButton(onClick={repository.toggleFavorite(bus.number);favorites=repository.getFavorites()}){
                                Icon(Icons.Default.Star,if(isFav)"З обраних" else "В обрані",tint=if(isFav) AccentGold else MaterialTheme.colorScheme.outline)
                            }
                        }
                    } else BusCard(
                        bus = bus,
                        nextDeparture = nextDep,
                        isFavorite = isFav,
                        isSelected = bus.number == selectedBusNumber,
                        onToggleFavorite = {
                            repository.toggleFavorite(bus.number)
                            favorites = repository.getFavorites()
                        },
                        onClick = { onSelectBus(bus) }
                    )
                }
            }
        }
    }
}
