package com.decio.skipii

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
    var trending by mutableStateOf(false)
        private set
    var category by mutableIntStateOf(0)
        private set

    /** All, then the topics; each is a search for that topic over the past week, most watched first (InnerTube.trending). */
    val categories = listOf("All", "Gaming", "Music", "Sports", "Podcasts", "Others")

    fun choose(trending: Boolean) { this.trending = trending }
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
            Option(Icons.Rounded.Person, "My feed", "Videos picked for you, from your own history.", !HomeMode.trending) { HomeMode.choose(false) }
            Option(Icons.Rounded.TrendingUp, "Trending", "The most watched videos on YouTube this week, worldwide.", HomeMode.trending) { HomeMode.choose(true) }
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
    val feed = lib.trending[index]
    androidx.compose.runtime.LaunchedEffect(index) { feed.ensureLoaded() }
    androidx.compose.runtime.key(index) {
        FeedList(
            feed, contentPadding, onOpen,
            header = { item(key = "trendingChips") { TrendingChips() } },
            scrollToTop = scrollToTop, indicatorTop = indicatorTop, gridExtra = gridExtra, autoplay = true,
        )
    }
}
