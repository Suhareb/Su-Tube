package com.decio.skipii

import android.content.Context
import android.telephony.TelephonyManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Locale

/**
 * Where YouTube thinks the videos are for: the "region" sent with every request (Home, search, Trending, related). The
 * choice is in Settings > Language; "Automatic" follows the phone (network, then SIM, then language setting).
 * Texts stay English whatever the region, because the app reads YouTube's English wording.
 */
object Region {
    private var prefs: android.content.SharedPreferences? = null
    private var auto = "US"
    @Volatile private var current = "US"

    /** The region picked in Settings (null: automatic). */
    var picked by mutableStateOf<String?>(null)
        private set

    /** Set by the main screen: refreshes the feeds that came from the old region. */
    var onChanged: (() -> Unit)? = null

    /** Regions YouTube serves (ISO 3166 country codes). */
    val codes = listOf(
        "DZ", "AR", "AU", "AT", "AZ", "BH", "BD", "BY", "BE", "BO", "BA", "BR", "BG", "KH", "CA", "CL", "CO", "CR", "HR", "CY",
        "CZ", "DK", "DO", "EC", "EG", "SV", "EE", "FI", "FR", "GE", "DE", "GH", "GR", "GT", "HN", "HK", "HU", "IS", "IN", "ID",
        "IQ", "IE", "IL", "IT", "JM", "JP", "JO", "KZ", "KE", "KW", "LA", "LV", "LB", "LY", "LT", "LU", "MY", "MT", "MX", "ME",
        "MA", "NP", "NL", "NZ", "NI", "NG", "MK", "NO", "OM", "PK", "PA", "PG", "PY", "PE", "PH", "PL", "PT", "PR", "QA", "RO",
        "RU", "SA", "SN", "RS", "SG", "SK", "SI", "ZA", "KR", "ES", "LK", "SE", "CH", "TW", "TZ", "TH", "TN", "TR", "UG", "UA",
        "AE", "GB", "US", "UY", "VE", "VN", "YE", "ZW",
    )

    fun init(context: Context) {
        val p = context.getSharedPreferences("region", Context.MODE_PRIVATE)
        prefs = p
        val tm = context.getSystemService(TelephonyManager::class.java)
        val guess = listOf(tm?.networkCountryIso, tm?.simCountryIso, Locale.getDefault().country)
            .firstOrNull { !it.isNullOrBlank() && it.uppercase() in codes }
        auto = guess?.uppercase() ?: "US"
        picked = p.getString("code", null)?.takeIf { it in codes }
        current = picked ?: auto
    }

    /** The region in use now. */
    val code: String get() = current

    /** What Automatic resolves to on this phone. */
    val automatic: String get() = auto

    /** The country in English, for search terms (the app reads YouTube's English wording whatever the phone's language). */
    fun englishName(code: String): String = Locale("", code).getDisplayCountry(Locale.ENGLISH).ifBlank { code }

    fun name(code: String): String = Locale("", code).getDisplayCountry(Locale.getDefault()).ifBlank { code }

    /** "Uganda" or "Uganda (automatic)", for Settings and the Home panel. */
    fun label(): String = name(current) + if (picked == null) " (automatic)" else ""

    fun choose(code: String?) {
        if (code == picked) return
        picked = code
        current = code ?: auto
        prefs?.edit()?.apply { if (code == null) remove("code") else putString("code", code) }?.apply()
        ResponseCache.clear()
        onChanged?.invoke()
    }
}
