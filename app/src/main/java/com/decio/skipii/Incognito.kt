package com.decio.skipii

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Incognito: while it is on the app behaves as if nobody were signed in. Nothing is sent with the account (no
 * cookies, no signature), so YouTube sees no one; nothing watched is added to YouTube's history, the phone's
 * "continue watching", resume positions or search history; Home shows public videos, and the Library, Subscriptions,
 * likes and comments go quiet. It lasts until it's turned off or the app is closed: it never comes back by itself.
 *
 * It works through [Account.signedIn], which is false while this is on, so everything that already
 * needs an account steps aside without knowing why.
 */
object Incognito {
    var on by mutableStateOf(false)
        private set

    fun toggle() {
        on = !on
        // Answers kept for one view of the app aren't kept for the other.
        ResponseCache.clear()
    }
}
