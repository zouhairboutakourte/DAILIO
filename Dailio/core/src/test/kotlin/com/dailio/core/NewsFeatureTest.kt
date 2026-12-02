package com.dailio.core

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class NewsFeatureTest {
    @Test fun offByDefaultAndOnlyExplicitOneTurnsItOn() {
        assertFalse(NewsFeature.isEnabled(null)); assertFalse(NewsFeature.isEnabled("")); assertFalse(NewsFeature.isEnabled("0")); assertFalse(NewsFeature.isEnabled("true"))
        assertTrue(NewsFeature.isEnabled(NewsFeature.value(true))); assertFalse(NewsFeature.isEnabled(NewsFeature.value(false)))
    }
    @Test fun newsFlagDoesNotChangeTheProfile() {
        val p = UserProfile(language = "fr", currencyCode = "EUR", setupDone = true)
        assertEquals(p, UserProfile.fromSettings(p.toSettings() + (NewsFeature.KEY to "1")))
        assertFalse(p.toSettings().containsKey(NewsFeature.KEY))
    }
}
