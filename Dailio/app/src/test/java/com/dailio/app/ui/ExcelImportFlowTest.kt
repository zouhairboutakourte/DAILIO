package com.dailio.app.ui

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.*
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.dailio.app.data.FinanceDatabase
import com.dailio.core.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*

/**
 * R1 continuation stage B: new-panel flow test - load, sheet choice, preview, destination pick,
 * confirm, undo. Synthetic CSV fixture only.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w360dp-h740dp-xhdpi")
class ExcelImportFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()
    private fun t(k: String) = Ui.t("xi.$k")

    private fun csv() = ("Date,Description,Catégorie,Montant\n" +
        "26/03/2027,Achat thé,Food,12.50\n" +
        "27/03/2027,Salaire,Salary,700.00\n" +
        "10/03/2027,Daret A,Daret,100.00\n").toByteArray()

    private fun count(st: AppState, table: String): Long = st.helper.readableDatabase
        .rawQuery("SELECT COUNT(*) FROM $table", null).use { it.moveToFirst(); it.getLong(0) }

    private fun flow(lang: String, rtl: Boolean) {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        Ui.profile = UserProfile(language = lang, currencyCode = "MAD", setupDone = true)
        val st = AppState(ctx)
        st.helper.writableDatabase.execSQL(
            "INSERT INTO daret(name, monthly_minor, total_months, collect_month_number, first_month, created_on) VALUES('Daret A',10000,12,1,'2027-01','2027-01-01')")
        try {
            rule.setContent {
                MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg, onPrimary = Navy, onSurface = MainText)) {
                    CompositionLocalProvider(androidx.compose.ui.platform.LocalLayoutDirection provides if (rtl) androidx.compose.ui.unit.LayoutDirection.Rtl else androidx.compose.ui.unit.LayoutDirection.Ltr) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {
                        ExcelImportPanel(st, {}, testBytes = csv(), testName = "flow.csv",
                            testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
                    }
                    }
                }
            }
            // Load finishes: sheet candidates listed (first preselected).
            rule.waitUntil(20_000) { rule.onAllNodesWithText(t("choose_sheet")).fetchSemanticsNodes().isNotEmpty() }
            // Choose the sheet/profile mapping explicitly (two candidates, same sheet).
            rule.onNodeWithText("Generic expenses/income sheet", substring = true).performScrollTo().performClick()
            rule.onNodeWithText(t("preview")).performScrollTo().performClick()
            // Preview shows the parsed rows; nothing written yet.
            rule.waitUntil(20_000) { rule.onAllNodesWithText("#2 2027-03-26", substring = true).fetchSemanticsNodes().isNotEmpty() }
            assertTrue(st.repo.all().isEmpty())
            assertEquals(0, count(st, "daret_payment"))
            // RTL: numbers/dates are wrapped in bidi isolates; LTR: none.
            val bidi = rule.onAllNodesWithText("⁦", substring = true).fetchSemanticsNodes().size
            if (rtl) assertTrue(bidi >= 3) else assertEquals(0, bidi)
            // Destination picker: the suggestion is prefilled; the user picks the daret explicitly.
            rule.onAllNodesWithText(t("dest.daret") + ":", substring = true).onFirst().performScrollTo().performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText(t("dest.skip")).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText("Daret A 2027-03", substring = true).onLast().performClick()
            // Unknown categories need the explicit approval.
            val boxes = rule.onAllNodes(isToggleable()).fetchSemanticsNodes()
            if (boxes.isNotEmpty()) rule.onAllNodes(isToggleable()).onFirst().performScrollTo().performClick()
            rule.onNodeWithText(t("confirm")).performScrollTo().assertIsEnabled().performClick()
            // Confirm: 2 transactions + 1 daret payment, provenance marker on the daret row.
            rule.waitUntil(20_000) { st.repo.all().size == 2 }
            rule.waitUntil(20_000) { count(st, "daret_payment") == 1L }
            assertEquals(3, count(st, "import_row"))
            // Undo: batch button, then the dialog confirmation.
            rule.waitUntil(20_000) { rule.onAllNodesWithText(t("undo"), substring = true).fetchSemanticsNodes().isNotEmpty() }
            rule.onAllNodesWithText(t("undo"), substring = true).onFirst().performScrollTo().performClick()
            rule.waitUntil(5_000) { rule.onAllNodesWithText(t("undo"), substring = true).fetchSemanticsNodes().size >= 2 }
            rule.onNode(isDialog()).assertExists()
            assertEquals(2, st.repo.all().size)          // dialog open: nothing deleted yet
            rule.onAllNodesWithText(t("undo"), substring = true).onLast().performClick()
            rule.waitUntil(20_000) { st.repo.all().isEmpty() }
            rule.onNode(isDialog()).assertDoesNotExist()
            rule.waitUntil(20_000) { count(st, "daret_payment") == 0L }
            assertEquals(0, count(st, "money_currency"))
        } finally { st.close() }
    }

    @Test fun enChooseSheetPreviewDestinationConfirmUndo() = flow("en", rtl = false)
    @Test fun arRtlChooseSheetPreviewDestinationConfirmUndo() = flow("ar", rtl = true)

    private fun foreignCurrency(lang: String) {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME)
        Ui.profile = UserProfile(language = lang, currencyCode = "MAD", setupDone = true)
        val st = AppState(ctx)
        val csv = ("Date,Description,Catégorie,Montant\n" +
            "26/03/2027,Achat thé,Food,12.50\n" +
            "27/03/2027,Bread,Food,\u20AC3.00\n").toByteArray()
        try {
            rule.setContent {
                MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg, onPrimary = Navy, onSurface = MainText)) {
                    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {
                        ExcelImportPanel(st, {}, testBytes = csv, testName = "fx.csv",
                            testScope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined))
                    }
                }
            }
            rule.waitUntil(20_000) { rule.onAllNodesWithText(t("choose_sheet")).fetchSemanticsNodes().isNotEmpty() }
            rule.onNodeWithText("Generic expenses/income sheet", substring = true).performScrollTo().performClick()
            rule.onNodeWithText(t("preview")).performScrollTo().performClick()
            rule.waitUntil(20_000) { rule.onAllNodesWithText("#3 2027-03-27", substring = true).fetchSemanticsNodes().isNotEmpty() }
            // The foreign row is visibly flagged and is never written (legacy blocked the whole import;
            // the R1 panel holds it as AMBIGUOUS and lets the valid rows in).
            rule.onAllNodesWithText("#3 2027-03-27", substring = true).onFirst().assertExists()
            rule.onNodeWithText(t("state.ambiguous"), substring = true).assertExists()
            rule.onNodeWithText(t("confirm")).performScrollTo().assertIsNotEnabled() // unknown categories pending
            val boxes = rule.onAllNodes(isToggleable()).fetchSemanticsNodes()
            if (boxes.isNotEmpty()) rule.onAllNodes(isToggleable()).onFirst().performScrollTo().performClick()
            rule.onNodeWithText(t("confirm")).performScrollTo().assertIsEnabled().performClick()
            rule.waitUntil(20_000) { st.repo.all().isNotEmpty() }
            assertEquals(1, st.repo.all().size)
            assertEquals("Achat thé", st.repo.all().single().description)
        } finally { st.close() }
    }

    @Test fun enForeignCurrencyRowHeldNeverWritten() = foreignCurrency("en")
    @Test fun arForeignCurrencyRowHeldNeverWritten() = foreignCurrency("ar")
}
