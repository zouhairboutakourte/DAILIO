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
class ExcelImportUiStatusTest {
    @get:Rule val rule=createAndroidComposeRule<ComponentActivity>()
    private val ctx:Application get()=ApplicationProvider.getApplicationContext()
    private fun shot(n:String) {rule.waitForIdle();val v=rule.activity.window.decorView;val b=android.graphics.Bitmap.createBitmap(v.width,v.height,android.graphics.Bitmap.Config.ARGB_8888);v.draw(android.graphics.Canvas(b));val dir=File("/tmp/excel-shots");dir.mkdirs();File(dir,"$n.png").outputStream().use {b.compress(android.graphics.Bitmap.CompressFormat.PNG,100,it)}}
    private fun run(lang:String,code:String) {
        ctx.deleteDatabase(FinanceDatabase.DATABASE_NAME);Ui.profile=UserProfile(language=lang,currencyCode=code,setupDone=true)
        val st=AppState(ctx)
        fun row(vararg s:String)=s.map { XlsxCell(it) }
        val book=XlsxBook(listOf(XlsxSheet("Dépenses",listOf(row("Date","Catégorie","Description","Montant (DH)"),row("2027-03-27","Food","Tea","12.50")))))
        try {
            rule.setContent {MaterialTheme(colorScheme=darkColorScheme(primary=Cyan,secondary=Green,background=Navy,surface=PanelBg,onPrimary=Navy,onSurface=MainText)) {Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(10.dp)) {ExcelImportPanelLegacy(st,{},book)}}}
            rule.onNodeWithText(Ui.t("xi.st.none")).performScrollTo().assertExists()
            rule.onNodeWithText(Ui.t("xi.pick")).performScrollTo().assertIsEnabled()
            if(code=="MAD") {
                rule.onAllNodesWithText(Ui.t("xi.why_mad"),substring=true).assertCountEquals(0)
                rule.onNodeWithText(Ui.t("xi.preview")).performScrollTo().assertIsEnabled()
            } else {
                rule.onNodeWithText(Ui.t("xi.why_mad")+": "+ltr(code)).performScrollTo().assertExists()
                rule.onNodeWithText(Ui.t("xi.preview")).performScrollTo().assertIsNotEnabled()
            }
            shot("p2-$lang-$code")
        } finally {st.close()}
    }
    @Test fun enUsdExplains()=run("en","USD")
    @Test fun arUsdExplains()=run("ar","USD")
    @Test fun enMadNoExplanation()=run("en","MAD")
}
