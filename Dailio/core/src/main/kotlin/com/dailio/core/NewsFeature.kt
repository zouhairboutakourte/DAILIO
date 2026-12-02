package com.dailio.core

/** Optional News tab. OFF unless the user turns it on. In this version it has no network and no data access. */
object NewsFeature {
    const val KEY = "feature.news"
    fun isEnabled(stored: String?): Boolean = stored == "1"
    fun value(enabled: Boolean): String = if (enabled) "1" else "0"
}
