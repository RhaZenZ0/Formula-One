package com.rhazenz0.f1info.ui.wec

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rhazenz0.f1info.AppGraph
import com.rhazenz0.f1info.data.timing.TrackOutline
import com.rhazenz0.f1info.data.wec.ClassificationRow
import com.rhazenz0.f1info.data.wec.WecReplay
import com.rhazenz0.f1info.data.wec.WecSessionData
import com.rhazenz0.f1info.data.wec.WecTime
import com.rhazenz0.f1info.ui.components.ChartLegend
import com.rhazenz0.f1info.ui.components.ChartSeries
import com.rhazenz0.f1info.ui.components.EmptyState
import com.rhazenz0.f1info.ui.components.LineChart
import com.rhazenz0.f1info.ui.components.Loadable
import com.rhazenz0.f1info.ui.components.LoadableContent
import com.rhazenz0.f1info.ui.components.Pill
import com.rhazenz0.f1info.ui.components.SectionCard
import com.rhazenz0.f1info.ui.components.Selector
import com.rhazenz0.f1info.ui.components.StatTile
import com.rhazenz0.f1info.ui.components.TeamBar
import com.rhazenz0.f1info.ui.components.TrackCar
import com.rhazenz0.f1info.ui.components.TrackPositionsMap
import com.rhazenz0.f1info.ui.components.userMessage
import com.rhazenz0.f1info.ui.theme.F1Colors
import com.rhazenz0.f1info.ui.theme.TimingText
import com.rhazenz0.f1info.util.TimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class WecSessionViewModel(private val id: String) : ViewModel() {
    private val _state = MutableStateFlow<Loadable<WecSessionData>>(Loadable.Loading)
    val state: StateFlow<Loadable<WecSessionData>> = _state
    private val _outline = MutableStateFlow<TrackOutline?>(null)
    val outline: StateFlow<TrackOutline?> = _outline

    init { load() }

    fun load(force: Boolean = false) {
        _state.value = Loadable.Progress("Downloading timing results…")
        viewModelScope.launch {
            try {
                val session = AppGraph.wecSession(id) ?: throw IllegalStateException("Session not found.")
                val data = AppGraph.wecLoad(session, force)
                _state.value = Loadable.Ready(data)
                WecReplay.circuitKeyFor(session.event)?.let { key ->
                    val year = session.seasonName.takeLast(4).toIntOrNull() ?: java.time.Year.now().value
                    _outline.value = runCatching { AppGraph.circuits.outline(key, year) }.getOrNull()
                }
            } catch (e: Exception) {
                _state.value = Loadable.Error(e.userMessage())
            }
        }
    }
}

private enum class WecTab(val title: String) { Results("Results"), Track("Track"), Laps("Lap times"), Progress("Race progress"), Stints("Drivers & pits"), Weather("Weather") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WecSessionScreen(
    id: String,
    onBack: () -> Unit,
    vm: WecSessionViewModel = viewModel(key = "wec-$id") { WecSessionViewModel(id) },
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val outline by vm.outline.collectAsStateWithLifecycle()
    val parts = id.split('|')
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = {
                Column {
                    Text(parts.getOrNull(3) ?: "Session", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${parts.getOrNull(1).orEmpty()} ${parts.getOrNull(0).orEmpty()} · ${parts.getOrNull(2).orEmpty()}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = { IconButton(onClick = { vm.load(force = true) }) { Icon(Icons.Filled.Refresh, "Reload") } },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        LoadableContent(state, onRetry = { vm.load(true) }) { data -> WecTabs(data, outline) }
    }
}

@Composable
fun WecTabs(data: WecSessionData, outline: TrackOutline?, initialTab: Int = 0, initialReplaySeconds: Double? = null) {
    val tabs = WecTab.entries.filter { t ->
        when (t) {
            WecTab.Track, WecTab.Progress, WecTab.Stints, WecTab.Laps -> data.laps.isNotEmpty()
            WecTab.Weather -> data.weather.isNotEmpty()
            WecTab.Results -> data.classification.isNotEmpty()
        }
    }
    var index by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, (tabs.size - 1).coerceAtLeast(0))) }
    var carClass by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = tabs.getOrElse(index) { tabs.first() }
    Column(Modifier.fillMaxSize()) {
        ScrollableTabRow(selectedTabIndex = tabs.indexOf(selected), edgePadding = 8.dp, containerColor = MaterialTheme.colorScheme.background) {
            tabs.forEachIndexed { i, t ->
                Tab(
                    selected = t == selected, onClick = { index = i }, text = { Text(t.title) },
                    selectedContentColor = F1Colors.Red, unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (selected != WecTab.Weather && data.classes.size > 1) {
            ClassChips(data.classes, carClass) { carClass = it }
        }
        when (selected) {
            WecTab.Results -> ResultsTab(data, carClass)
            WecTab.Track -> TrackTab(data, outline, carClass, initialReplaySeconds)
            WecTab.Laps -> LapsTab(data, carClass)
            WecTab.Progress -> ProgressTab(data, carClass)
            WecTab.Stints -> StintsTab(data, carClass)
            WecTab.Weather -> WeatherTab(data)
        }
    }
}

@Composable
private fun ClassChips(classes: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        FilterChip(selected = selected == null, onClick = { onSelect(null) }, label = { Text("All classes") })
        classes.forEach { c ->
            FilterChip(
                selected = selected == c, onClick = { onSelect(c) },
                label = { Text(c, fontWeight = FontWeight.Bold) },
                leadingIcon = { TeamBar(F1Colors.wecClass(c), 14.dp) },
            )
        }
    }
}

private fun fmtLap(s: Double?): String = TimeFormat.formatLapTime(s)

private fun gapLabel(r: ClassificationRow, leader: ClassificationRow?): String = when {
    r.position == leader?.position -> r.totalTime.ifBlank { "Leader" }
    r.gapFirst.isNotBlank() -> if (r.gapFirst.any { it.isLetter() }) r.gapFirst.lowercase(Locale.ROOT) else "+${r.gapFirst}"
    else -> ""
}

@Composable
private fun ResultsTab(data: WecSessionData, carClass: String?) {
    val rows = data.classification.filter { carClass == null || it.carClass == carClass }
    if (rows.isEmpty()) { EmptyState("No classification published."); return }
    val leader = rows.first()
    val fastest = rows.filter { it.fastestLap != null }.minByOrNull { it.fastestLap!! }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("WINNER", "#${leader.number} ${leader.team}", Modifier.weight(1.4f), compact = true)
                StatTile("FASTEST LAP", fastest?.let { "#${it.number} ${fmtLap(it.fastestLap)}" } ?: "—", Modifier.weight(1f), F1Colors.Purple, compact = true)
            }
        }
        items(rows, key = { it.number }) { r ->
            val classPos = data.classification.filter { it.carClass == r.carClass }.indexOf(r) + 1
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(r.position?.toString() ?: "-", fontWeight = FontWeight.Black)
                    if (carClass == null) Text("P$classPos", fontSize = 10.sp, color = F1Colors.wecClass(r.carClass))
                }
                TeamBar(F1Colors.wecClass(r.carClass), 34.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("#${r.number}", fontWeight = FontWeight.Black)
                        Spacer(Modifier.width(6.dp))
                        Text(r.team, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(r.drivers.joinToString(" · "), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "${r.vehicle} · ${r.laps ?: 0} laps · best ${fmtLap(r.fastestLap)}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    if (!r.status.equals("Classified", ignoreCase = true) && r.status.isNotBlank()) {
                        Pill(r.status.uppercase(Locale.ROOT), MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        Text(gapLabel(r, leader), style = TimingText, textAlign = TextAlign.End)
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        }
    }
}

private val speeds = listOf(1, 10, 60, 300)

private fun clock(seconds: Double): String {
    val s = seconds.toLong().coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s % 3600) / 60, s % 60)
}

/** Time of day at race time [t], from the first lap's crossing time. */
private fun timeOfDay(data: WecSessionData, t: Double): String? {
    val lap = data.laps.values.firstOrNull()?.firstOrNull() ?: return null
    val tod = WecTime.seconds(lap.timeOfDay) ?: return null
    val start = tod - (lap.elapsed ?: return null)
    val s = ((start + t) % 86400 + 86400) % 86400
    return String.format(Locale.US, "%02d:%02d", (s / 3600).toInt(), ((s % 3600) / 60).toInt())
}

@Composable
private fun TrackTab(data: WecSessionData, circuit: TrackOutline?, carClass: String?, initialSeconds: Double?) {
    val replay = remember(data) { WecReplay(data) }
    val outline = remember(circuit) { circuit ?: WecReplay.ringOutline() }
    var t by rememberSaveable(replay.startSeconds) { mutableDoubleStateOf(initialSeconds ?: replay.startSeconds) }
    var playing by remember { mutableStateOf(false) }
    var speed by rememberSaveable { mutableIntStateOf(60) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(playing, speed) {
        if (!playing) return@LaunchedEffect
        var last = withFrameMillis { it }
        while (playing) {
            val now = withFrameMillis { it }
            t = (t + (now - last) / 1000.0 * speed).coerceAtMost(replay.endSeconds)
            last = now
            if (t >= replay.endSeconds) playing = false
        }
    }
    val all = replay.at(t)
    val cars = all.filter { carClass == null || it.carClass == carClass }
    val leaderLap = (all.firstOrNull()?.distance?.toInt() ?: 0) + 1
    val typicalLap = remember(data) {
        data.laps.values.flatten().mapNotNull { it.lapTime }.sorted().let { if (it.isEmpty()) 210.0 else it[it.size / 2] }
    }

    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            SectionCard("Race replay", Modifier.padding(12.dp)) {
                TrackPositionsMap(
                    outline,
                    cars.map { c ->
                        val (x, y) = outline.pointAt(c.lapFraction.toFloat())
                        TrackCar(c.number, "#${c.number}", F1Colors.wecClass(c.carClass), x, y,
                            if (carClass == null) c.position else c.classPosition, dimmed = c.inPit)
                    },
                    selected = selected,
                ) { selected = it }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilledIconButton(onClick = {
                        if (t >= replay.endSeconds) t = replay.startSeconds
                        playing = !playing
                    }) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (playing) "Pause" else "Play") }
                    Spacer(Modifier.width(8.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Lap $leaderLap · ${clock(t - replay.startSeconds)}", fontWeight = FontWeight.Bold)
                        timeOfDay(data, t)?.let {
                            Text("$it track time", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                val span = (replay.endSeconds - replay.startSeconds).coerceAtLeast(1.0)
                Slider(
                    value = ((t - replay.startSeconds) / span).toFloat().coerceIn(0f, 1f),
                    onValueChange = { t = replay.startSeconds + it * span },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Speed", style = MaterialTheme.typography.labelSmall)
                    speeds.forEach { s -> FilterChip(selected = speed == s, onClick = { speed = s }, label = { Text("${s}×", fontSize = 12.sp) }) }
                }
                Text(
                    if (circuit == null) "Circuit shown as a ring. Cars move between the official timing loops."
                    else "Cars move between the official timing loops; faded cars are in the pit lane.",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        val leader = cars.firstOrNull()
        items(cars, key = { it.number }) { c ->
            val row = data.car(c.number)
            Row(
                Modifier.fillMaxWidth().clickable { selected = c.number }.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text((if (carClass == null) c.position else c.classPosition).toString(), Modifier.width(30.dp), fontWeight = FontWeight.Black)
                TeamBar(F1Colors.wecClass(c.carClass), 22.dp)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text("#${c.number} ${row?.team.orEmpty()}", fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (selected == c.number) F1Colors.Red else Color.Unspecified)
                    Text(c.driver, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                }
                if (c.inPit) { Pill("PIT", F1Colors.PitBlue, Color.White); Spacer(Modifier.width(6.dp)) }
                val behind = (leader?.distance ?: c.distance) - c.distance
                Text(
                    when {
                        c == leader -> "Leader"
                        behind >= 1 -> "+${behind.toInt()} lap${if (behind >= 2) "s" else ""}"
                        else -> String.format(Locale.US, "+%.0fs", behind * typicalLap)
                    },
                    style = TimingText,
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        }
    }
}

private fun carLabel(data: WecSessionData, number: String): String {
    val r = data.car(number)
    return "#$number ${r?.team ?: data.laps[number]?.firstOrNull()?.team.orEmpty()}"
}

private fun carOrder(data: WecSessionData, carClass: String?): List<String> {
    val fromResults = data.classification.filter { carClass == null || it.carClass == carClass }.map { it.number }
    val rest = data.laps.keys.filter { it !in fromResults && (carClass == null || data.classOf(it) == carClass) }
    return fromResults.filter { data.laps.containsKey(it) } + rest
}

@Composable
private fun LapsTab(data: WecSessionData, carClass: String?) {
    val order = carOrder(data, carClass)
    if (order.isEmpty()) { EmptyState("No laps for this class."); return }
    var car by rememberSaveable(carClass) { mutableStateOf(order.first()) }
    if (car !in order) car = order.first()
    val laps = data.laps[car].orEmpty()
    val clean = laps.filter { it.lapTime != null && !it.pitIn && it.pitTime == null && it.flag == "GF" }
    val best = clean.mapNotNull { it.lapTime }.minOrNull()
    val bestSectors = (0..2).map { i -> clean.mapNotNull { it.sectors.getOrNull(i) }.minOrNull() }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item {
            Selector("Car", order, car, { carLabel(data, it) }, { car = it }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
        }
        item {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("BEST LAP", fmtLap(best), Modifier.weight(1f), F1Colors.Purple, compact = true)
                StatTile("LAPS", laps.size.toString(), Modifier.weight(0.7f), compact = true)
                StatTile("TOP SPEED", laps.mapNotNull { it.topSpeed }.maxOrNull()?.let { "${it.toInt()} km/h" } ?: "—", Modifier.weight(1f), compact = true)
            }
        }
        if (clean.size >= 3) {
            item {
                SectionCard("Lap times (green-flag laps)", Modifier.padding(12.dp)) {
                    val sorted = clean.mapNotNull { it.lapTime }.sorted()
                    LineChart(
                        listOf(ChartSeries(car, FloatArray(clean.size) { clean[it].lap.toFloat() }, FloatArray(clean.size) { clean[it].lapTime!!.toFloat() }, F1Colors.wecClass(data.classOf(car)))),
                        height = 160.dp,
                        yMin = (sorted.first() - 1).toFloat(),
                        yMax = (sorted[sorted.size / 2] * 1.04).toFloat(),
                        yLabel = { fmtLap(it.toDouble()).substringBeforeLast('.') },
                        xLabel = { "L${it.toInt()}" },
                    )
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
                listOf("LAP" to 38.dp, "TIME" to 74.dp, "S1" to 58.dp, "S2" to 70.dp, "S3" to 70.dp).forEach { (h, w) ->
                    Text(h, Modifier.width(w), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text("KM/H", Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.End)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }
        items(laps.reversed(), key = { it.lap }) { lap ->
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(lap.lap.toString(), Modifier.width(38.dp), fontWeight = FontWeight.Bold)
                    Text(fmtLap(lap.lapTime), Modifier.width(74.dp), style = TimingText,
                        color = if (lap.lapTime != null && lap.lapTime == best) F1Colors.Purple else Color.Unspecified, fontWeight = FontWeight.Bold)
                    lap.sectors.forEachIndexed { i, s ->
                        Text(fmtLap(s), Modifier.width(if (i == 0) 58.dp else 70.dp), maxLines = 1, style = TimingText,
                            color = if (s != null && s == bestSectors[i]) F1Colors.Purple else Color.Unspecified)
                    }
                    Text(lap.topSpeed?.toInt()?.toString().orEmpty(), Modifier.weight(1f), style = TimingText, textAlign = TextAlign.End)
                }
                Row(Modifier.padding(start = 38.dp, top = 2.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(lap.driverName, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (lap.pitIn) Pill("IN", F1Colors.PitBlue, Color.White)
                    lap.pitTime?.let { Pill("PIT ${String.format(Locale.US, "%.0fs", it)}", F1Colors.PitBlue.copy(alpha = 0.7f), Color.White) }
                    flagLabel(lap.flag)?.let { (label, color) -> Pill(label, color) }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        }
    }
}

/** Flag shown at the line, as coded in the timing files. */
internal fun flagLabel(code: String): Pair<String, Color>? = when (code.uppercase(Locale.ROOT)) {
    "", "GF" -> null
    "FCY" -> "FCY" to Color(0xFFFF9800)
    "SF", "SC" -> "SAFETY CAR" to Color(0xFFFF9800)
    "YF" -> "YELLOW" to F1Colors.Yellow
    "RF" -> "RED" to F1Colors.Red
    "FF" -> "FINISH" to Color(0xFFE5E5E5)
    else -> code to Color(0xFFBDBDBD)
}

@Composable
private fun ProgressTab(data: WecSessionData, carClass: String?) {
    val cls = carClass ?: data.classes.firstOrNull()
    val series by produceState<List<ChartSeries>?>(null, data, cls) {
        value = withContext(Dispatchers.Default) {
            val replay = WecReplay(data)
            val span = replay.endSeconds - replay.startSeconds
            // Long races: one point per hour, like the official hourly classifications.
            val steps = if (span > 4 * 3600) (span / 3600).toInt().coerceAtLeast(1) else 30
            val times = (1..steps).map { replay.startSeconds + span * it / steps }
            val classCars = data.laps.keys.filter { data.classOf(it) == cls }.toSet()
            val snaps = times.map { t -> replay.standings(t).filter { it in classCars } }
            val cars = data.classification.filter { it.carClass == cls }.take(6).map { it.number }
            val palette = listOf(Color(0xFFE10600), Color(0xFF2F6FE0), Color(0xFF2BB673), Color(0xFFF5C518), Color(0xFFB138DD), Color(0xFF00BCD4), Color(0xFFFF9800), Color(0xFFE5E5E5))
            cars.mapIndexed { i, n ->
                val xs = FloatArray(times.size) { ((times[it] - replay.startSeconds) / 3600).toFloat() }
                val ys = FloatArray(times.size) { k -> snaps[k].indexOf(n).let { if (it < 0) Float.NaN else (it + 1).toFloat() } }
                ChartSeries("#$n", xs, ys, palette[i % palette.size])
            }
        }
    }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item {
            SectionCard("Position in ${cls.orEmpty()} over the race") {
                val s = series
                if (s == null) {
                    Text("Working it out…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    LineChart(s, height = 280.dp, yMin = 1f, yMax = 8f, invertY = true, xLabel = { "${it.toInt()}h" }, yLabel = { "P${it.toInt()}" })
                    ChartLegend(s.map { it.label to it.color }.take(3))
                    if (s.size > 3) ChartLegend(s.drop(3).map { it.label to it.color })
                    Text("Top six finishers in the class, hour by hour for long races. Positions are counted as in the official standings: laps completed, then who crossed the line first.",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun StintsTab(data: WecSessionData, carClass: String?) {
    val order = carOrder(data, carClass)
    if (order.isEmpty()) { EmptyState("No laps for this class."); return }
    var car by rememberSaveable(carClass) { mutableStateOf(order.first()) }
    if (car !in order) car = order.first()
    val stints = data.stints(car)
    val stops = data.pitStops().filter { it.number == car }
    LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
        item { Selector("Car", order, car, { carLabel(data, it) }, { car = it }, Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) }
        item {
            Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StatTile("PIT STOPS", stops.size.toString(), Modifier.weight(1f), compact = true)
                StatTile("TIME IN PITS", stops.mapNotNull { it.pitTime }.sum().let { clock(it).removePrefix("0:") }, Modifier.weight(1f), compact = true)
                StatTile("DRIVERS", stints.map { it.driverName }.distinct().size.toString(), Modifier.weight(0.8f), compact = true)
            }
        }
        item {
            SectionCard("Driver time", Modifier.padding(horizontal = 12.dp)) {
                val laps = data.laps[car].orEmpty()
                stints.groupBy { it.driverName }.forEach { (driver, list) ->
                    val count = list.sumOf { it.toLap - it.fromLap + 1 }
                    val seconds = laps.filter { it.driverName == driver }.sumOf { it.lapTime ?: 0.0 }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(driver, Modifier.weight(1f), fontWeight = FontWeight.Bold)
                        Text("$count laps · ${clock(seconds)}", style = TimingText)
                    }
                }
            }
        }
        item { Text("STINTS", Modifier.padding(start = 12.dp, top = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(stints, key = { "${it.fromLap}" }) { s ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("L${s.fromLap}–${s.toLap}", Modifier.width(86.dp), style = TimingText)
                Text(s.driverName, Modifier.weight(1f))
                Text("${s.toLap - s.fromLap + 1} laps", Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
                Text(fmtLap(s.bestLap), style = TimingText)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        }
        item { Text("PIT STOPS", Modifier.padding(start = 12.dp, top = 12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        items(stops, key = { "p${it.lap}" }) { p ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Lap ${p.lap}", Modifier.width(70.dp), fontWeight = FontWeight.Bold)
                Text(if (p.driverIn != p.driverOut) "${p.driverIn} → ${p.driverOut}" else p.driverIn, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text(p.pitTime?.let { String.format(Locale.US, "%.1fs", it) } ?: "—", style = TimingText)
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
        }
        item {
            Text("Pit time is the time from pit entry to exit, including any driver change and refuelling.",
                Modifier.padding(12.dp), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun WeatherTab(data: WecSessionData) {
    val w = data.weather
    val latest = w.lastOrNull() ?: run { EmptyState("No weather data."); return }
    val t0 = w.first().epochSeconds!!
    val xs = FloatArray(w.size) { (w[it].epochSeconds!! - t0) / 3600f }
    fun ys(f: (com.rhazenz0.f1info.data.wec.WecWeather) -> Double?) = FloatArray(w.size) { f(w[it])?.toFloat() ?: Float.NaN }
    val hours: (Float) -> String = { "${it.toInt()}h" }
    LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            SectionCard("At the end of the session") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("TRACK", latest.trackTemp?.let { "${it}°C" } ?: "—", Modifier.weight(1f), F1Colors.Soft, compact = true)
                    StatTile("AIR", latest.airTemp?.let { "${it}°C" } ?: "—", Modifier.weight(1f), compact = true)
                    StatTile("HUMIDITY", latest.humidity?.let { "${it.toInt()}%" } ?: "—", Modifier.weight(1f), compact = true)
                    StatTile("RAIN", if (w.any { it.rain }) "Yes" else "No", Modifier.weight(0.8f), compact = true)
                }
            }
        }
        item {
            SectionCard("Temperature (°C)") {
                LineChart(listOf(ChartSeries("Track", xs, ys { it.trackTemp }, F1Colors.Soft), ChartSeries("Air", xs, ys { it.airTemp }, F1Colors.PitBlue)), height = 170.dp, xLabel = hours)
                ChartLegend(listOf("Track" to F1Colors.Soft, "Air" to F1Colors.PitBlue))
            }
        }
        item { SectionCard("Humidity (%)") { LineChart(listOf(ChartSeries("Humidity", xs, ys { it.humidity }, F1Colors.Intermediate)), height = 120.dp, xLabel = hours) } }
        item { SectionCard("Wind (km/h)") { LineChart(listOf(ChartSeries("Wind", xs, ys { it.windKph }, F1Colors.Hard)), height = 120.dp, yMin = 0f, xLabel = hours) } }
        if (w.any { it.rain }) {
            item {
                SectionCard("Rain") {
                    LineChart(listOf(ChartSeries("Rain", xs, FloatArray(w.size) { if (w[it].rain) 1f else 0f }, F1Colors.Wet, stepped = true)),
                        height = 70.dp, yMin = 0f, yMax = 1f, xLabel = hours, yLabel = { if (it > 0.5f) "Rain" else "Dry" })
                }
            }
        }
    }
}
