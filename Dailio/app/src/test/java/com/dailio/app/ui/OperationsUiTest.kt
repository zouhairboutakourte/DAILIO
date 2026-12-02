package com.dailio.app.ui
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.dailio.core.*
import com.dailio.app.data.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.*
import androidx.compose.ui.graphics.asAndroidBitmap
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk=[34],qualifiers="w360dp-h740dp-xhdpi")
class OperationsUiTest {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private val ctx:Application get()=ApplicationProvider.getApplicationContext()
    private fun shot(n:String) {rule.waitForIdle();val v=rule.activity.window.decorView;val b=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val dir=File("/tmp/excel-shots");dir.mkdirs();File(dir,"$n.png").outputStream().use {b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}
    private fun ms(m:Int,d:Int)=java.time.LocalDate.of(2027,m,d).atTime(12,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun setup(lang:String):AppState {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language=lang,currencyCode="MAD",setupDone=true)
        val st=AppState(ctx)
        st.repo.add("Tea",1250,TransactionType.EXPENSE,"Food",ms(3,1));st.repo.add("Bus",700,TransactionType.EXPENSE,"Transport",ms(3,10));st.repo.add("Salary",800000,TransactionType.INCOME,"Revenu",ms(3,27))
        rule.setContent {MaterialTheme(colorScheme=darkColorScheme(primary=Cyan,secondary=Green,background=Navy,surface=PanelBg,onPrimary=Navy,onSurface=MainText)) {
            var v by remember { mutableStateOf(0) }
            CompositionLocalProvider(LocalLayoutDirection provides if(lang=="ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {OperationsScreen(st,v,{v++})}}}}
        return st
    }
    @Test fun deleteNeedsConfirmAndBacksUp() {
        val st=setup("en")
        try {
            rule.onNodeWithText("Tea",substring=true).assertExists()
            rule.onAllNodesWithText(Ui.t("common.delete"))[0].performScrollTo().performClick()
            rule.onNodeWithText(Ui.t("tx.delete_title")).assertExists();shot("p3-en-delete-confirm")
            rule.onNodeWithText(Ui.t("common.cancel")).performClick()
            assertEquals(3,st.repo.all().size);assertEquals(0,st.editor.backups().size)
            rule.onAllNodesWithText(Ui.t("common.delete"))[0].performScrollTo().performClick()
            rule.onNode(hasText(Ui.t("common.delete")) and hasAnyAncestor(isDialog())).performClick()
            rule.waitForIdle()
            assertEquals(2,st.repo.all().size);assertEquals(1,st.editor.backups().size)
        } finally {st.close()}
    }
    @Test fun editSavesAndShowsUpdated() {
        val st=setup("en")
        try {
            rule.onAllNodesWithText(Ui.t("common.edit"))[0].performScrollTo().performClick()
            rule.onNodeWithText(Ui.t("tx.edit_title")).performScrollTo().assertExists();shot("p3-en-edit")
            rule.onNode(hasText(Ui.t("fin.desc")) and hasSetTextAction()).performTextReplacement("Salary March")
            rule.onNodeWithText(Ui.t("common.save")).performScrollTo().performClick()
            rule.waitForIdle()
            assertTrue(st.repo.all().any { it.description=="Salary March" });assertEquals(3,st.repo.all().size);assertEquals(1,st.editor.backups().size)
            rule.onNodeWithText(Ui.t("tx.updated")).performScrollTo().assertExists()
        } finally {st.close()}
    }
    @Test fun searchFiltersAndClears() {
        val st=setup("en")
        try {
            rule.onNode(hasText(Ui.t("tx.search")) and hasSetTextAction()).performTextInput("bus")
            rule.waitForIdle()
            rule.onNodeWithText("Tea",substring=true).assertDoesNotExist()
            rule.onNodeWithText(Ui.t("tx.shown")+": 1\u00A0/\u00A01").performScrollTo().assertExists();shot("p3-en-filtered")
            rule.onNode(hasText(Ui.t("tx.search")) and hasSetTextAction()).performTextReplacement("zzzz")
            rule.onNodeWithText(Ui.t("tx.nomatch")).performScrollTo().assertExists()
            rule.onNodeWithText(Ui.t("tx.clear")).performScrollTo().performClick()
            rule.onNodeWithText("Tea",substring=true).assertExists()
        } finally {st.close()}
    }
    @Test fun arRtlCounterOneLineAndNegativeAmountsIsolated() {
        val st=setup("ar")
        try {
            val counter=Ui.t("tx.shown")+": \u2066"+"3\u00A0/\u00A03"+"\u2069"
            rule.onNodeWithText(counter).performScrollTo().assertExists()
            // every signed amount is one LTR-isolated run, so the minus can never jump to the far side
            val minus=rule.onAllNodesWithText("\u2066-DH",substring=true).fetchSemanticsNodes().size
            val plus=rule.onAllNodesWithText("\u2066+",substring=true).fetchSemanticsNodes().size
            assertEquals(2,minus);assertEquals(1,plus)
            // dates are isolated too
            assertTrue(rule.onAllNodesWithText("\u2066",substring=true).fetchSemanticsNodes().size>=6)
            shot("p31-ar-rtl-operations")
        } finally {st.close()}
    }
    @Test fun enHasNoBidiMarksInRows() {
        val st=setup("en")
        try { assertEquals(0,rule.onAllNodesWithText("\u2066",substring=true).fetchSemanticsNodes().size) } finally {st.close()}
    }
    @Test fun arRenders() { val st=setup("ar"); try { rule.onNodeWithText(Ui.t("tx.search")).assertExists();shot("p3-ar-operations") } finally {st.close()} }
}
