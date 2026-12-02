package com.dailio.app.ui

import android.app.Application
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.ComponentActivity
import androidx.test.core.app.ApplicationProvider
import com.dailio.app.data.TransactionType
import com.dailio.core.BudgetMode
import com.dailio.core.LanguagePacks
import com.dailio.core.Money
import com.dailio.core.UserProfile
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w393dp-h900dp-xhdpi")
class UiFlowTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val ctx: Application get() = ApplicationProvider.getApplicationContext()

    private fun seed(lang: String, currency: String, budget: BudgetMode = BudgetMode.PER_CATEGORY, setup: Boolean = true, data: Boolean = true) {
        val st = AppState(ctx)
        try {
            st.ledger.saveProfile(UserProfile(language = lang, region = Ui.regionFor(lang), currencyCode = currency, budgetMode = budget, setupDone = setup))
            if (!data) return
            st.ledger.addDefaultCategories()
            val today = LocalDate.now()
            fun at(d: LocalDate) = d.atTime(12, 0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
            st.repo.add("Salary", 800000, TransactionType.INCOME, "Revenu", at(today.withDayOfMonth(1)))
            val cats = st.ledger.categories().map { it.name }
            val a = cats.getOrElse(0) { "Divers" }; val b = cats.getOrElse(1) { "Divers" }; val c = cats.getOrElse(2) { "Divers" }
            listOf(Triple("Groceries", 52800L, a), Triple("Taxi", 14000L, b), Triple("Cinema", 21000L, c), Triple("Market", 31000L, a)).forEachIndexed { i, (n, v, cat) ->
                st.repo.add(n, v, TransactionType.EXPENSE, cat, at(today.minusDays(i.toLong())))
            }
            st.repo.add("Old groceries", 61000, TransactionType.EXPENSE, a, at(today.minusMonths(1)))
            st.repo.add("Old rent", 120000, TransactionType.EXPENSE, b, at(today.minusMonths(2)))
            val key = DashboardKey.of(st)
            st.ledger.setCap(key, st.ledger.categories()[0].id, Money(66000))
            st.ledger.addDebt("Ali", Money(240000), today)
            st.planner.addHabit("Walk 30 min", 5, today.minusDays(10)); st.planner.addHabit("Read 10 pages", 7, today.minusDays(10))
            val h = st.planner.habits(); st.planner.check(h[0].id, today); st.planner.check(h[0].id, today.minusDays(1))
            st.tasks.addTask("Pay electricity bill", today, today); st.tasks.addTask("Call the accountant", today.minusDays(2), today)
            st.planner.addEvent("Bank appointment", today.plusDays(1), com.dailio.core.Repeat.NONE)
        } finally { st.close() }
    }

    private fun tabs() = rule.onAllNodes(SemanticsMatcher("sub tab") { n ->
        n.config.getOrNull(SemanticsProperties.ContentDescription)?.any { it.startsWith("tab:") } == true })
    private fun nav(n: String) = rule.onNodeWithContentDescription("nav:$n")
    private fun shot(name: String) {
        val dir = File("/tmp/shots"); dir.mkdirs()
        rule.waitForIdle()
        val v = rule.activity.window.decorView
        val w = v.width.coerceAtLeast(1); val h = v.height.coerceAtLeast(1)
        val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
        v.draw(android.graphics.Canvas(bmp))
        File(dir, "$name.png").outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
    }
    private fun ai(lang: String) = rule.onNodeWithContentDescription(LanguagePacks.catalog().get(lang, "nav.ai", emptyMap()))
    private fun send(text: String) {
        rule.onNodeWithContentDescription("ai:input").performTextInput(text)
        rule.onNodeWithContentDescription("ai:send").performClick(); rule.waitForIdle()
    }
    private fun rows(): List<com.dailio.app.data.FinanceTransaction> { val st = AppState(ctx); try { return st.repo.all() } finally { st.close() } }

    @Test fun navigation_every_section_and_subtab_renders() {
        seed("en", "USD"); rule.setContent { DailioRoot() }; rule.waitForIdle()
        shot("en-home")
        for (n in listOf("FINANCE", "PLANNER", "MORE")) {
            nav(n).performClick(); rule.waitForIdle()
            val count = tabs().fetchSemanticsNodes().size
            assertTrue("$n has sub tabs", count >= 3)
            for (i in 0 until count) { tabs()[i].performClick(); rule.waitForIdle(); shot("en-${n.lowercase()}-$i") }
        }
        nav("HOME").performClick(); rule.waitForIdle()
    }

    @Test fun ai_button_opens_chat_and_back_closes() {
        seed("en", "USD"); rule.setContent { DailioRoot() }; rule.waitForIdle()
        ai("en").performClick(); rule.waitForIdle()
        rule.onNodeWithContentDescription("ai:input").assertExists(); shot("en-ai-open")
        rule.onNodeWithContentDescription("ai:close").performClick(); rule.waitForIdle()
        nav("HOME").assertExists()
    }

    @Test fun assistant_draft_is_saved_only_after_confirm() {
        seed("en", "USD"); rule.setContent { DailioRoot() }; rule.waitForIdle()
        val before = rows().size
        ai("en").performClick(); rule.waitForIdle()
        send("25 coffee")
        shot("en-ai-draft")
        assertEquals("nothing saved before confirm", before, rows().size)
        rule.onNodeWithContentDescription("ai:cancel").performClick(); rule.waitForIdle()
        assertEquals("cancel saves nothing", before, rows().size)
        send("income 100 freelance")
        send("30 pizza")
        rule.onAllNodesWithContentDescription("ai:confirm").onFirst().assertExists()
    }

    @Test fun assistant_confirm_with_category_saves_one_row() {
        seed("en", "USD"); rule.setContent { DailioRoot() }; rule.waitForIdle()
        val before = rows().size
        ai("en").performClick(); rule.waitForIdle()
        send("salary 500")
        rule.onNodeWithContentDescription("ai:confirm").performClick(); rule.waitForIdle()
        assertEquals(before + 1, rows().size)
        assertTrue(rows().any { it.amountMinor == 50000L && it.type == TransactionType.INCOME })
        shot("en-ai-saved")
    }

    @Test fun assistant_answers_questions_without_writing() {
        seed("en", "USD"); rule.setContent { DailioRoot() }; rule.waitForIdle()
        val before = rows().size
        ai("en").performClick(); rule.waitForIdle()
        send("how much did I spend?"); send("what is left?"); send("my debts?"); send("month summary")
        shot("en-ai-answers")
        assertEquals(before, rows().size)
    }

    @Test fun setup_two_steps_then_home() {
        seed("en", "USD", BudgetMode.NONE, setup = false, data = false); rule.setContent { DailioRoot() }; rule.waitForIdle()
        shot("en-setup-1")
        rule.onNodeWithText("Next").performScrollTo().performClick(); rule.waitForIdle()
        shot("en-setup-2")
        rule.onNodeWithText("Start").performScrollTo().performClick(); rule.waitForIdle()
        nav("HOME").assertExists()
    }

    private fun langFlow(lang: String, cur: String) {
        seed(lang, cur); rule.setContent { DailioRoot() }; rule.waitForIdle()
        shot("$lang-home")
        ai(lang).performClick(); rule.waitForIdle(); send("25 cafe"); shot("$lang-ai")
        rule.onNodeWithContentDescription("ai:close").performClick(); rule.waitForIdle()
        nav("FINANCE").performClick(); rule.waitForIdle(); shot("$lang-finance")
        nav("PLANNER").performClick(); rule.waitForIdle(); shot("$lang-planner")
        nav("MORE").performClick(); rule.waitForIdle(); shot("$lang-more")
    }
    @Test fun french_flow() = langFlow("fr", "MAD")
    @Test fun arabic_rtl_flow() = langFlow("ar", "AED")
    @Test fun darija_flow() = langFlow("ary", "MAD")
    @Test fun spanish_flow() = langFlow("es", "MXN")
    @Test fun darija_latin_flow() = langFlow("ary-Latn", "MAD")

    @Test fun no_budget_hides_budget_tab_and_empty_home_works() {
        seed("en", "USD", BudgetMode.NONE, data = false); rule.setContent { DailioRoot() }; rule.waitForIdle()
        shot("en-home-empty")
        nav("FINANCE").performClick(); rule.waitForIdle()
        rule.onNodeWithText("Budget").assertDoesNotExist()
    }
}
internal object DashboardKey { fun of(st: AppState) = assistantModel(st).periodKey }
