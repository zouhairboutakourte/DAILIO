package com.dailio.app.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.dailio.app.data.FinanceDatabase
import com.dailio.core.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/**
 * Ported from legacy ExcelImportUiStatusTest to the R1 panel. The legacy MAD-only lock
 * (xi.why_mad + disabled preview) is gone by R1 design: the import currency is a user choice
 * with the profile currency preselected. Same remaining assertions: initial status, pick enabled.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
class ExcelImportStatusTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private fun t(k: String) = Ui.t("xi.$k")

    private fun run(lang: String) {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        Ui.profile = UserProfile(language = lang, currencyCode = "MAD", setupDone = true)
        val st = AppState(ctx)
        try {
            rule.setContent {
                MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg, onPrimary = Navy, onSurface = MainText)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {
                        ExcelImportPanel(st, {})
                    }
                }
            }
            rule.onNodeWithText(t("st.none")).performScrollTo().assertExists()
            rule.onNodeWithText(t("pick")).performScrollTo().assertIsEnabled()
        } finally { st.close() }
    }

    @Test fun enInitialStatusAndPickEnabled() = run("en")
    @Test fun arInitialStatusAndPickEnabled() = run("ar")
    @Test fun frInitialStatusAndPickEnabled() = run("fr")
}
