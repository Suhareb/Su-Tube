package com.decio.skipii

import android.os.Handler
import android.os.Looper

/**
 * Lets the player try again by itself when the connection comes back: a video that failed for want of one (or on
 * YouTube's "confirm you're not a bot" check, which a new connection often clears) starts again the moment the
 * network works, such as right after airplane mode is turned off. The window sets [hook]; the network callback in
 * the Application calls [connectionBack].
 */
object ConnectionRetry {
    /** Runs on the main thread when the connection is back; null while no window is up. */
    @Volatile
    var hook: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())

    fun connectionBack() {
        // A moment for the connection to settle (DNS, the first requests) before asking again.
        main.postDelayed({
            hook?.invoke()
            FeedRetry.connectionBack()
        }, 800)
    }
}
