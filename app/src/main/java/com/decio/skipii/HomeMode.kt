package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the Home tab shows: the person's own feed (YouTube's recommendations) or Trending (the most watched this week,
 * worldwide, by topic). A long press on the Home button opens [HomeModeSheet] to choose.
 */
object HomeMode {
    /** 0 My feed, 1 Trending, 2 Region (top videos of the chosen region). */
    var mode by mutableIntStateOf(0)
        private set
    val trending: Boolean get() = mode == 1
    val regional: Boolean get() = mode == 2
    var category by mutableIntStateOf(0)
        private set

    private var prefs: android.content.SharedPreferences? = null

    /** The country of the Region view: its own choice, separate from Settings > Language > Region (starts as the phone's). */
    var regionCode by mutableStateOf("US")
        private set

    /** Set by the main screen: reads the regional feeds again after [regionCode] changed. */
    var onRegionChanged: (() -> Unit)? = null

    fun init(context: android.content.Context) {
        val p = context.getSharedPreferences("home_mode", android.content.Context.MODE_PRIVATE)
        prefs = p
        regionCode = p.getString("region", null)?.takeIf { it in Region.codes } ?: Region.automatic
    }

    fun chooseRegion(code: String) {
        if (code == regionCode) return
        regionCode = code
        prefs?.edit()?.putString("region", code)?.apply()
        onRegionChanged?.invoke()
    }

    /** All, then the topics; each is a search for that topic over the past week, most watched first (InnerTube.trending). */
    val categories = listOf("All", "Gaming", "Music", "Sports", "Podcasts", "News", "Others")

    fun chooseMode(mode: Int) { this.mode = mode }
    fun choose(category: Int) { this.category = category.coerceIn(0, categories.lastIndex) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeModeSheet(onDismiss: () -> Unit, onPicked: () -> Unit) {
    val c = MaterialTheme.colorScheme
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            @Composable
            fun Option(icon: ImageVector, title: String, line: String, selected: Boolean, onClick: () -> Unit) {
                Row(
                    Modifier.fillMaxWidth()
                        .pressable(pressedScale = 0.98f) { Haptics.fire(Haptics.Kind.CONFIRM, Haptics.Category.UI); onClick(); onPicked() }
                        .background(if (selected) c.primaryContainer else c.surfaceContainerHigh, RoundedCornerShape(22.dp))
                        .padding(horizontal = 18.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, null, tint = if (selected) c.onPrimaryContainer else c.onSurface, modifier = Modifier.size(26.dp))
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp, color = if (selected) c.onPrimaryContainer else c.onSurface)
                        Text(line, fontSize = 13.sp, color = if (selected) c.onPrimaryContainer else c.onSurfaceVariant)
                    }
                    if (selected) Icon(Icons.Rounded.Check, null, tint = c.onPrimaryContainer, modifier = Modifier.size(22.dp))
                }
            }
            Option(Icons.Rounded.Person, "My feed", "Videos picked for you, from your own history.", HomeMode.mode == 0) { HomeMode.chooseMode(0) }
            Option(Icons.Rounded.TrendingUp, "Trending", "The most watched videos on YouTube this week, worldwide.", HomeMode.mode == 1) { HomeMode.chooseMode(1) }
            Option(Icons.Rounded.Public, "Region", "Top videos in ${Region.name(HomeMode.regionCode)}. Pick the country on that page; it is separate from Settings.", HomeMode.mode == 2) { HomeMode.chooseMode(2) }
        }
    }
}


/** The category chips across the top of Trending. */
@Composable
fun TrendingChips() {
    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(HomeMode.categories.size, key = { "tc-$it" }) { i ->
            SearchFilterPill(HomeMode.categories[i], HomeMode.category == i) { Haptics.fire(Haptics.Kind.TICK, Haptics.Category.UI); HomeMode.choose(i) }
        }
    }
}

/** Trending for the chosen topic, in the Home tab's place. */
@Composable
fun TrendingList(
    lib: LibraryData,
    contentPadding: androidx.compose.foundation.layout.PaddingValues,
    onOpen: (VideoItem) -> Unit,
    scrollToTop: Int,
    indicatorTop: androidx.compose.ui.unit.Dp,
    gridExtra: (@Composable (Modifier) -> Unit)?,
) {
    val index = HomeMode.category
    val feed = if (HomeMode.regional) lib.regional[index] else lib.trending[index]
    androidx.compose.runtime.LaunchedEffect(index, HomeMode.mode, HomeMode.regionCode) { feed.ensureLoaded() }
    androidx.compose.runtime.key(index, HomeMode.mode) {
        FeedList(
            feed, contentPadding, onOpen,
            header = {
                if (HomeMode.regional) item(key = "regionNote") {
                    var picking by androidx.compose.runtime.remember { mutableStateOf(false) }
                    Text(
                        "Top videos in ${Region.name(HomeMode.regionCode)}  ▾",
                        Modifier.pressable { picking = true }.padding(start = 20.dp, top = 12.dp, bottom = 6.dp, end = 20.dp),
                        fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = MaterialTheme.colorScheme.primary,
                    )
                    if (picking) HomeRegionDialog { picking = false }
                }
                item(key = "trendingChips") { TrendingChips() }
            },
            scrollToTop = scrollToTop, indicatorTop = indicatorTop, gridExtra = gridExtra, autoplay = true,
        )
    }
}

/** Picks the country of the Region view (only that view: the rest of the app keeps the region from Settings). */
@Composable
private fun HomeRegionDialog(onDismiss: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val names = androidx.compose.runtime.remember { Region.codes.map { it to Region.name(it) }.sortedBy { it.second } }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Top videos in", fontWeight = FontWeight.ExtraBold) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.androidx_maxHeight()) {
                items(names.size, key = { names[it].first }) { i ->
                    val (code, name) = names[i]
                    val selected = HomeMode.regionCode == code
                    Row(
                        Modifier.fillMaxWidth().pressable(pressedScale = 0.98f) { HomeMode.chooseRegion(code); onDismiss() }.padding(horizontal = 6.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(name, Modifier.weight(1f), fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium, color = if (selected) c.primary else c.onSurface)
                        if (selected) Icon(Icons.Rounded.Check, null, tint = c.primary, modifier = Modifier.size(20.dp))
                    }
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

private fun Modifier.androidx_maxHeight(): Modifier = this.heightIn(max = 420.dp)
