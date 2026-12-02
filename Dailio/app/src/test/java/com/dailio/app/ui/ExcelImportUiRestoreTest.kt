package com.dailio.app.ui
import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.core.app.ApplicationProvider
import com.dailio.core.*
import com.dailio.app.data.FinanceDatabase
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
class ExcelImportUiRestoreTest {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private val ctx:Application get()=ApplicationProvider.getApplicationContext()
    private fun shot(n:String) {rule.waitForIdle();val v=rule.activity.window.decorView;val b=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val dir=File("/tmp/excel-shots");dir.mkdirs();File(dir,"$n.png").outputStream().use {b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}
    private fun zip(parts:Map<String,String>):ByteArray { val o=java.io.ByteArrayOutputStream();java.util.zip.ZipOutputStream(o).use { z -> parts.forEach { (n,v) -> z.putNextEntry(java.util.zip.ZipEntry(n));z.write(v.toByteArray());z.closeEntry() } };return o.toByteArray() }
    private fun row(i:Int,date:String,amount:String)="""<row r="$i"><c r="A$i" t="inlineStr"><is><t>$date</t></is></c><c r="B$i" t="inlineStr"><is><t>Food</t></is></c><c r="C$i" t="inlineStr"><is><t>Synthetic tea $i</t></is></c><c r="D$i"><v>$amount</v></c></row>"""
    /** Synthetic workbook: sheet Dépenses, headers Date | Catégorie | Description | Montant (DH). */
    private fun fixture(name:String="Dépenses"):File {
        val bytes=zip(mapOf(
            "xl/workbook.xml" to """<workbook xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="$name" r:id="b"/></sheets></workbook>""",
            "xl/_rels/workbook.xml.rels" to """<Relationships><Relationship Id="b" Target="worksheets/sheet2.xml"/></Relationships>""",
            "xl/sharedStrings.xml" to """<sst><si><t>Date</t></si><si><t>Catégorie</t></si><si><t>Description</t></si><si><r><t>Montant</t></r><r><t> (DH)</t></r></si></sst>""",
            "xl/worksheets/sheet2.xml" to """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c><c r="B1" t="s"><v>1</v></c><c r="C1" t="s"><v>2</v></c><c r="D1" t="s"><v>3</v></c></row>${row(2,"2027-03-26","12.50")}${row(3,"2027-03-27","7.00")}</sheetData></worksheet>"""))
        return File.createTempFile("synthetic",".xlsx").also { it.writeBytes(bytes) }
    }
    private fun uriOf(f:File)=android.net.Uri.fromFile(f).toString()
    private fun begin(uri:String,tester:androidx.compose.ui.test.junit4.StateRestorationTester,st:AppState) {
        tester.setContent {MaterialTheme(colorScheme=darkColorScheme(primary=Cyan,secondary=Green,background=Navy,surface=PanelBg,onPrimary=Navy,onSurface=MainText)) {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {ExcelImportPanelLegacy(st,{},null,uri)}}}
    }
    private fun waitRead() { rule.waitUntil(15000) { rule.onAllNodesWithText(Ui.t("xi.st.ok"),substring=true).fetchSemanticsNodes().isNotEmpty() || rule.onAllNodesWithText(Ui.t("xi.st.fail"),substring=true).fetchSemanticsNodes().isNotEmpty() } }

    @Test fun realBytesReadOffMainThenStateAndMappingSurviveRecreation() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language="en",currencyCode="MAD",setupDone=true)
        val st=AppState(ctx);val tester=androidx.compose.ui.test.junit4.StateRestorationTester(rule);val f=fixture()
        try {
            begin(uriOf(f),tester,st);waitRead()
            rule.onNodeWithText(Ui.t("xi.st.ok"),substring=true).assertExists()
            rule.onNodeWithText("sheet Dépenses found",substring=true).performScrollTo().assertExists()
            rule.onNodeWithText("2 read ${f.length()} bytes",substring=true).assertExists()
            // change mapping: Description -> none
            rule.onNodeWithText(Ui.t("xi.description")+": 3. Description").performScrollTo().performClick()
            rule.onNode(hasText("-") and hasAnyAncestor(isPopup())).performClick()
            rule.onNodeWithText(Ui.t("xi.description")+": -").performScrollTo().assertExists()
            rule.waitForIdle()
            // Activity recreation: everything remembered is dropped, only saved state survives
            tester.emulateSavedInstanceStateRestore();waitRead()
            rule.onNodeWithText("sheet Dépenses found",substring=true).performScrollTo().assertExists()
            rule.onNodeWithText(Ui.t("xi.description")+": -").performScrollTo().assertExists()
            shot("p32-restored")
        } finally {st.close();f.delete()}
    }
    @Test fun unreadableUriShowsStageNotBlank() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language="en",currencyCode="MAD",setupDone=true)
        val st=AppState(ctx);val tester=androidx.compose.ui.test.junit4.StateRestorationTester(rule)
        try {
            begin("file:///no/such/synthetic.xlsx",tester,st);waitRead()
            rule.onNodeWithText(Ui.t("xi.st.fail"),substring=true).performScrollTo().assertExists()
            rule.onNodeWithText("FAILED at 2 open",substring=true).performScrollTo().assertExists()
        } finally {st.close()}
    }
    @Test fun wrongSheetNameReportsMissingSheetStage() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language="en",currencyCode="MAD",setupDone=true)
        val st=AppState(ctx);val tester=androidx.compose.ui.test.junit4.StateRestorationTester(rule);val f=fixture("Sheet1")
        try {
            begin(uriOf(f),tester,st);waitRead()
            rule.onNodeWithText("sheet Dépenses NOT found",substring=true).performScrollTo().assertExists()
            rule.onNodeWithText(Ui.t("xi.none")).performScrollTo().assertExists()
        } finally {st.close();f.delete()}
    }
    @Test fun notAZipFileShowsMessage() {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language="en",currencyCode="MAD",setupDone=true)
        val st=AppState(ctx);val tester=androidx.compose.ui.test.junit4.StateRestorationTester(rule);val f=File.createTempFile("bad",".xlsx").also { it.writeText("not a workbook") }
        try {
            begin(uriOf(f),tester,st);waitRead()
            rule.onNodeWithText("FAILED at 3 parse",substring=true).performScrollTo().assertExists()
        } finally {st.close();f.delete()}
    }
}
