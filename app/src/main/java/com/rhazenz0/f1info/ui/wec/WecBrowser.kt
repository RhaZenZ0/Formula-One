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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rhazenz0.f1info.AppGraph
import com.rhazenz0.f1info.data.timing.SessionRef
import com.rhazenz0.f1info.data.wec.WecEvent
import com.rhazenz0.f1info.data.wec.WecSeason
import com.rhazenz0.f1info.data.wec.WecSession
import com.rhazenz0.f1info.ui.components.EmptyState
import com.rhazenz0.f1info.ui.components.Loadable
import com.rhazenz0.f1info.ui.components.LoadableContent
import com.rhazenz0.f1info.ui.components.SectionCard
import com.rhazenz0.f1info.ui.components.Selector
import com.rhazenz0.f1info.ui.components.userMessage
import com.rhazenz0.f1info.ui.session.SessionBrowserScreen
import com.rhazenz0.f1info.ui.theme.F1Colors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class Series(val label: String) { F1("Formula 1"), WEC("WEC · Le Mans") }

/** The Sessions tab: Formula 1 timing archive or FIA WEC results. */
@Composable
fun SessionsHome(onOpenF1Session: (SessionRef) -> Unit, onOpenWecSession: (WecSession) -> Unit) {
    var series by rememberSaveable { mutableStateOf(Series.F1) }
    val chips: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Series.entries.forEach { s -> FilterChip(selected = series == s, onClick = { series = s }, label = { Text(s.label) }) }
        }
    }
    when (series) {
        Series.F1 -> SessionBrowserScreen(onOpenSession = onOpenF1Session, header = chips)
        Series.WEC -> WecBrowserScreen(onOpenSession = onOpenWecSession, header = chips)
    }
}

data class WecBrowserState(val seasons: List<WecSeason>, val season: WecSeason?, val events: List<WecEvent>)

class WecBrowserViewModel : ViewModel() {
    private val _state = MutableStateFlow<Loadable<WecBrowserState>>(Loadable.Loading)
    val state: StateFlow<Loadable<WecBrowserState>> = _state
    private var selected: WecSeason? = null

    init { load() }

    fun select(season: WecSeason) { selected = season; load() }

    fun load(force: Boolean = false) {
        _state.value = Loadable.Loading
        viewModelScope.launch {
            _state.value = try {
                val seasons = AppGraph.wecSeasons(force)
                val season = selected ?: seasons.firstOrNull()
                val events = season?.let { AppGraph.wecEvents(it, force) }.orEmpty()
                Loadable.Ready(WecBrowserState(seasons, season, events))
            } catch (e: Exception) {
                Loadable.Error(e.userMessage())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WecBrowserScreen(
    onOpenSession: (WecSession) -> Unit,
    header: @Composable () -> Unit = {},
    vm: WecBrowserViewModel = viewModel(),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val ready = (state as? Loadable.Ready)?.value
    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Sessions") },
            actions = {
                if (ready != null) {
                    Selector("Season", ready.seasons, ready.season, { it.name }, vm::select, Modifier.padding(end = 4.dp))
                }
                IconButton(onClick = { vm.load(force = true) }) { Icon(Icons.Filled.Refresh, "Refresh") }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
        )
        header()
        LoadableContent(state, onRetry = { vm.load(true) }) { s ->
            if (s.events.isEmpty()) { EmptyState("No results published for this season yet."); return@LoadableContent }
            LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item {
                    Text(
                        "FIA World Endurance Championship results from Al Kamel Systems, the official timekeeper: classification by class, every lap with sectors, drivers, pit stops, weather and a race replay.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                items(s.events.reversed(), key = { it.name }) { event ->
                    SectionCard(event.name) {
                        // WEC sessions first, then support races held at the same event.
                        val bySeries = event.sessions.groupBy { it.series }
                            .toList().sortedBy { (name, _) -> if ("WEC" in name.uppercase()) 0 else 1 }
                        bySeries.forEach { (seriesName, sessions) ->
                            Text(
                                seriesName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold,
                                color = if ("WEC" in seriesName.uppercase()) F1Colors.Red else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            sessions.reversed().forEach { session ->
                                Row(
                                    Modifier.fillMaxWidth().clickable { onOpenSession(session) }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(session.name, fontWeight = FontWeight.Bold)
                                        session.startLabel?.let {
                                            Text("$it track time", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                            }
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }
}
