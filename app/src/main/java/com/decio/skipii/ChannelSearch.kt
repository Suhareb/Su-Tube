package com.decio.skipii

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** The kinds a channel's search offers, in the order of its chips. */
private val ChannelKinds = listOf(
    SearchKind.All, SearchKind.Videos, SearchKind.Shorts, SearchKind.Posts, SearchKind.Music, SearchKind.Podcasts, SearchKind.Live,
)

/**
 * A channel's search, in place of its tabs: a box, the kind chips (all, videos, shorts, posts, music, podcasts, live)
 * and what the channel has for those words. It searches as you type (after a pause) and as you press search.
 */
fun LazyListScope.channelSearchItems(
    state: ChannelState,
    columns: Int,
    onOpen: (VideoItem) -> Unit,
    onOpenShorts: (ShortsList) -> Unit,
) {
    item(key = "chSearchBox") {
        // Typing waits a moment for the next letter; clearing the box clears the results at once.
        LaunchedEffect(state.searchQuery) {
            if (state.searchQuery.isNotBlank()) delay(550)
            state.runSearch()
        }
        androidx.compose.foundation.layout.Column {
            ListSearchField(
                value = state.searchQuery,
                onChange = state::updateSearchQuery,
                hint = stringResource(R.string.ui_channel_search_hint),
                modifier = Modifier.padding(top = 8.dp),
                onSearch = state::runSearch,
            )
            Spacer(Modifier.height(6.dp))
            KindChips(ChannelKinds, state.searchKind, onPick = state::pickSearchKind)
            Spacer(Modifier.height(8.dp))
        }
    }
    when {
        state.searchQuery.isBlank() -> item(key = "chSearchHint") {
            Text(
                stringResource(R.string.ui_channel_search_intro),
                color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 24.dp),
            )
        }
        state.searchLoading && state.searchVideos.isEmpty() && state.searchPosts.isEmpty() -> item(key = "chSearchSpin") {
            Box(Modifier.fillMaxWidth().padding(top = 40.dp), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 4.dp, modifier = Modifier.size(32.dp))
            }
        }
        state.searchError != null -> item(key = "chSearchError") {
            EmptyState(Icons.Rounded.CloudOff, stringResource(R.string.ui_search_error_title), state.searchError.orEmpty(),
                action = { PillButton(stringResource(R.string.ui_try_again), state::runSearch) })
        }
        state.searchDone && state.searchVideos.isEmpty() && state.searchPosts.isEmpty() -> item(key = "chSearchNone") {
            EmptyState(Icons.Rounded.Search, stringResource(R.string.ui_search_nothing_found), stringResource(R.string.ui_channel_search_none, state.searchQuery.trim()))
        }
        else -> {
            when (state.searchKind) {
                SearchKind.Shorts -> shortRows(state.searchVideos, (columns * 2).coerceAtMost(6)) { i -> onOpenShorts(ShortsList(state.searchVideos, i)) }
                SearchKind.Posts -> postRows(state.searchPosts, onOpen) {}
                else -> {
                    videoCards(state.searchVideos, columns, onOpen)
                    if (state.searchKind == SearchKind.All && state.searchPosts.isNotEmpty()) postRows(state.searchPosts, onOpen) {}
                }
            }
            if (state.searchHasMore) item(key = "chSearchMore") {
                LaunchedEffect(state.searchVideos.size + state.searchPosts.size) { state.loadMoreSearch() }
                Box(Modifier.fillMaxWidth().padding(24.dp), Alignment.Center) {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary, strokeWidth = 4.dp, modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}
