package com.dailio.app

import org.junit.Assert.*
import org.junit.Test
import java.io.File

/** Hardening: the app asks for no internet and no storage permission; backups and exports go through the system file picker. */
class NoNetworkTest {
    private val manifest get() = File("src/main/AndroidManifest.xml").readText()
    @Test fun noInternetPermission() { assertFalse(manifest.contains("android.permission.INTERNET")) }
    @Test fun noBroadStoragePermissions() {
        for (p in listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "MANAGE_EXTERNAL_STORAGE", "ACCESS_FINE_LOCATION", "READ_CONTACTS", "CAMERA", "RECORD_AUDIO"))
            assertFalse(p, manifest.contains(p))
    }
    @Test fun permissionsAreOnlyTheTwoExpected() {
        val perms = Regex("uses-permission android:name=\"([^\"]+)\"").findAll(manifest).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("android.permission.POST_NOTIFICATIONS", "android.permission.RECEIVE_BOOT_COMPLETED"), perms)
    }
    @Test fun backupDisabledOrExplicit() { assertTrue(manifest.contains("allowBackup")) }
}
