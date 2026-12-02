package com.dailio.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Phase 0 hygiene: backup exclusion rules and receiver export flags (file-based, like NoNetworkTest). */
class ManifestSecurityTest {
    private val manifest get() = File("src/main/AndroidManifest.xml").readText()

    @Test
    fun `manifest references data extraction rules`() {
        assertTrue(manifest.contains("""android:dataExtractionRules="@xml/data_extraction_rules""""))
    }

    @Test
    fun `manifest references full backup content rules`() {
        assertTrue(manifest.contains("""android:fullBackupContent="@xml/backup_rules""""))
    }

    @Test
    fun `data extraction rules file exists and excludes databases files and prefs`() {
        val rules = File("src/main/res/xml/data_extraction_rules.xml").readText()
        assertTrue(rules.contains("<data-extraction-rules>"))
        assertTrue(rules.contains("<cloud-backup>"))
        assertTrue(rules.contains("<device-transfer>"))
        listOf("database", "file", "sharedpref").forEach { domain ->
            assertTrue(rules.contains("""domain="$domain""""))
        }
    }

    @Test
    fun `full backup rules file exists and excludes databases files and prefs`() {
        val rules = File("src/main/res/xml/backup_rules.xml").readText()
        assertTrue(rules.contains("<full-backup-content>"))
        listOf("database", "file", "sharedpref").forEach { domain ->
            assertTrue(rules.contains("""domain="$domain""""))
        }
    }

    @Test
    fun `boot receiver is not exported`() {
        val receiver = Regex("""<receiver android:name="\.BootReceiver"[^>]*>""").find(manifest)?.value
        assertTrue(receiver != null)
        assertTrue(receiver!!.contains("""android:exported="false""""))
    }

    @Test
    fun `boot receiver still listens for boot completed so reminders reschedule`() {
        assertTrue(manifest.contains("android.intent.action.BOOT_COMPLETED"))
        assertTrue(manifest.contains("android.permission.RECEIVE_BOOT_COMPLETED"))
    }

    @Test
    fun `no internet permission is declared`() {
        assertFalse(manifest.contains("android.permission.INTERNET"))
    }
}
