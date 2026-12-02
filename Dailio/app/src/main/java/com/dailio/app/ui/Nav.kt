package com.dailio.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection

/** Entry point. Bottom bar: Home, Finance, [AI button], Planner, More. The AI chat opens full screen from the central button. */
@Composable
fun DailioRoot() {
    val context = LocalContext.current
    val st = remember { AppState(context).also { Ui.profile = it.ledger.profile() } }
    DisposableEffect(st) { onDispose { st.close() } }
    var nav by remember { mutableStateOf(Nav.HOME) }
    var ai by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(1) }
    var newsOn by remember { mutableStateOf(com.dailio.core.NewsFeature.isEnabled(st.ledger.getSetting(com.dailio.core.NewsFeature.KEY))) }
    var version by remember { mutableStateOf(0) }
    val bump = { version += 1 }
    val profile = Ui.profile
    val modules = remember(version) { Modules.enabled(st) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Cyan, secondary = Green, background = Navy, surface = PanelBg,
        onPrimary = Navy, onSecondary = Navy, onBackground = MainText, onSurface = MainText)) {
      CompositionLocalProvider(LocalLayoutDirection provides (if (profile.isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr)) {
        if (!profile.setupDone) {
            Column(Modifier.fillMaxSize().background(Navy).statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Title(Ui.t("setup.welcome")); Line(Ui.t("setup.subtitle")); Pill(Ui.t("setup.step", "n" to "$step"))
                if (step == 1) ProfileEditor(profile, { np -> st.ledger.saveProfile(np.copy(setupDone = false)); Ui.profile = np.copy(setupDone = false); step = 2 }, Ui.t("setup.next"), showPreset = true)
                else {
                    Title(Ui.t("setup2.title")); Line(Ui.t("setup2.sub"))
                    ModulesPanel(st, bump) { val p = Ui.profile.copy(setupDone = true); st.ledger.saveProfile(p); Ui.profile = p; bump() }
                }
            }
        } else if (ai) {
            AssistantScreen(st, bump) { ai = false }
        } else Box(Modifier.fillMaxSize().background(Navy)) {
            Box(Modifier.fillMaxSize()) {
                when (nav) {
                    Nav.HOME -> HomeScreen(st, version, { ai = true }, { nav = Nav.PLANNER }, modules)
                    Nav.FINANCE -> FinanceScreen(st, version, bump, modules)
                    Nav.PLANNER -> PlannerScreen(st, version, bump, modules)
                    Nav.MORE -> MoreScreen(st, version, bump, newsOn) { newsOn = it }
                }
            }
            Box(Modifier.align(androidx.compose.ui.Alignment.BottomCenter).navigationBarsPadding()) { BottomNav(nav, { nav = it }, { ai = true }) }
        }
      }
    }
}
