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
 * Ported from legacy ExcelImportUiRestoreTest to the R1 panel. The legacy panel re-read the picked
 * document and restored the column mapping after Activity recreation; the R1 panel keeps its state
 * in a ViewModel and re-runs the load. Same assertions: the sheet choice is back after recreation,
 * and a broken document shows a failure status instead of a blank panel.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
class ExcelImportRestoreTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private fun t(k: String) = Ui.t("xi.$k")

    private fun csv() = ("Date,Description,Catégorie,Montant\n" +
        "26/03/2027,Achat thé,Food,12.50\n" +
        "27/03/2027,Salaire,Salary,700.00\n").toByteArray()

    private fun content(tester: androidx.compose.ui.test.junit4.StateRestorationTester, st: AppState, bytes: ByteArray, name: String) {
        tester.setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg, onPrimary = Navy, onSurface = MainText)) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {
                    ExcelImportPanel(st, {}, testBytes = bytes, testName = name,
                        testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
                }
            }
        }
    }

    @Test fun sheetChoiceIsBackAfterRecreation() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        Ui.profile = UserProfile(language = "en", currencyCode = "MAD", setupDone = true)
        val st = AppState(ctx)
        val tester = androidx.compose.ui.test.junit4.StateRestorationTester(rule)
        try {
            content(tester, st, csv(), "flow.csv")
            rule.waitUntil(20_000) { rule.onAllNodesWithText(t("choose_sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Generic expenses/income sheet", substring = true).performScrollTo().assertExists()
            // Activity recreation: composition state is dropped, the load runs again.
            tester.emulateSavedInstanceStateRestore()
            rule.waitUntil(20_000) { rule.onAllNodesWithText(t("choose_sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Generic expenses/income sheet", substring = true).performScrollTo().assertExists()
        } finally { st.close() }
    }

    @Test fun brokenFileShowsFailureStatus() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        Ui.profile = UserProfile(language = "en", currencyCode = "MAD", setupDone = true)
        val st = AppState(ctx)
        val tester = androidx.compose.ui.test.junit4.StateRestorationTester(rule)
        try {
            content(tester, st, "not a workbook".toByteArray(), "bad.xlsx")
            rule.waitUntil(20_000) { rule.onAllNodesWithText("failed", substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("failed", substring = true).performScrollTo().assertExists()
        } finally { st.close() }
    }
}
