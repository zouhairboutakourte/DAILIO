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
class ExcelImportUiCurrencyTest {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private val ctx:Application get()=ApplicationProvider.getApplicationContext()
    private fun shot(n:String) {rule.waitForIdle();val v=rule.activity.window.decorView;val b=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val dir=File("/tmp/excel-shots");dir.mkdirs();File(dir,"$n.png").outputStream().use {b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}
    private fun run(lang:String,symbolRow:Boolean,formatRow:Boolean=false) {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language=lang,currencyCode="MAD",setupDone=true)
        val st=AppState(ctx)
        fun row(vararg s:String)=s.map { XlsxCell(it) }
        val rows=mutableListOf(row("Date","Catégorie","Description","Montant (DH)"),row("2027-03-27","Food","Tea","12.50 MAD"),row("2027-03-28","Transport","Bus","7.00 DH"))
        if(symbolRow) rows+=row("2027-03-29","Food","Bread","€3.00")
        if(formatRow) rows+=listOf(XlsxCell("2027-03-29"),XlsxCell("Food"),XlsxCell("Bread"),XlsxCell("3.00",java.math.BigDecimal("3.00"),foreignCurrency=true))
        val book=XlsxBook(listOf(XlsxSheet("Dépenses",rows)))
        try {
            rule.setContent {MaterialTheme(colorScheme=darkColorScheme(primary=Cyan,secondary=Green,background=Navy,surface=PanelBg,onPrimary=Navy,onSurface=MainText)) {CompositionLocalProvider(LocalLayoutDirection provides if(lang=="ar") LayoutDirection.Rtl else LayoutDirection.Ltr) {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {ExcelImportPanelLegacy(st,{},book)}}}}
            rule.onNodeWithText(Ui.t("xi.preview")).performScrollTo().performClick();rule.waitForIdle()
            val bidi=rule.onAllNodesWithText("\u2066",substring=true).fetchSemanticsNodes().size
            println("BIDI_ISOLATE_NODES lang=$lang count=$bidi")
            if(lang=="ar") assertTrue(bidi>=3) else assertEquals(0,bidi)
            if(symbolRow || formatRow) {
                rule.onNodeWithText("#4: "+Ui.t("xi.foreign_currency")).performScrollTo().assertExists()
                rule.onNodeWithText(Ui.t("xi.confirm")).performScrollTo().assertIsNotEnabled()
                shot("$lang-foreign-currency"+(if(formatRow) "-numfmt" else ""))
            } else {
                rule.onNodeWithText(Ui.t("xi.confirm")).performScrollTo().assertIsNotEnabled()
                rule.onNode(isToggleable()).performScrollTo().performClick()
                rule.onNodeWithText(Ui.t("xi.confirm")).performScrollTo().assertIsEnabled();shot("$lang-mad-ok")
            }
            assertTrue(st.repo.all().isEmpty())
        } finally {st.close()}
    }
    @Test fun enRejectsEuro()=run("en",true)
    @Test fun frRejectsEuro()=run("fr",true)
    @Test fun arRejectsEuro()=run("ar",true)
    @Test fun enRejectsNumberFormatCurrency()=run("en",false,true)
    @Test fun arRejectsNumberFormatCurrency()=run("ar",false,true)
    @Test fun enAcceptsMad()=run("en",false)
    @Test fun frAcceptsMad()=run("fr",false)
    @Test fun arAcceptsMad()=run("ar",false)
}
