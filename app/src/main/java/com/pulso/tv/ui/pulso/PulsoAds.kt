package com.pulso.tv.ui.pulso

import android.content.Context
import com.pulso.tv.util.prefs

/**
 * Ad blocking per channel. The setting in Settings is the general switch; on top of it the viewer can
 * let the ads of one channel play, to support that streamer. The choice is remembered.
 */
object PulsoAds {
    private const val PREF_ALLOWED = "pulso_ads_allowed" // channel logins whose ads are not blocked

    fun blockingEnabled(context: Context): Boolean =
        context.prefs().getBoolean(PulsoSettingsActivity.PREF_ADBLOCK, true)

    fun isAllowed(context: Context, channelLogin: String?): Boolean =
        !channelLogin.isNullOrBlank() &&
            context.prefs().getStringSet(PREF_ALLOWED, emptySet()).orEmpty().contains(channelLogin.lowercase())

    /** Whether this channel is to be played with the ad protection. */
    fun blocks(context: Context, channelLogin: String?): Boolean =
        blockingEnabled(context) && !isAllowed(context, channelLogin)

    fun setAllowed(context: Context, channelLogin: String, allowed: Boolean) {
        // a copy: the set returned by SharedPreferences must not be changed in place
        val channels = HashSet(context.prefs().getStringSet(PREF_ALLOWED, emptySet()).orEmpty())
        if (allowed) channels.add(channelLogin.lowercase()) else channels.remove(channelLogin.lowercase())
        context.prefs().edit().putStringSet(PREF_ALLOWED, channels).apply()
    }
}
