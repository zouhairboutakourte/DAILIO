package com.dailio.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun ModulesPanel(st: AppState, bump: () -> Unit, onDone: (() -> Unit)? = null) {
    var on by remember { mutableStateOf(Modules.enabled(st)) }
    var msg by remember { mutableStateOf("") }
    Panel(Ui.t("mod.title")) {
        Modules.ALL.forEach { m ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Text(Ui.t("mod.$m"), color = MainText, modifier = Modifier.weight(1f))
                Switch(checked = m in on, onCheckedChange = { c -> on = if (c) on + m else on - m })
            }
        }
        Button(onClick = { Modules.save(st, on); msg = Ui.t("mod.saved"); bump(); onDone?.invoke() }) { Text(if (onDone != null) Ui.t("setup.start") else Ui.t("common.save")) }
    }
    Msg(msg)
}

@Composable
internal fun MoreScreen(st: AppState, version: Int, bump: () -> Unit, newsOn: Boolean, onNews: (Boolean) -> Unit) {
    var sel by remember { mutableStateOf(0) }
    val entries = mutableListOf<Pair<String, @Composable () -> Unit>>().apply {
        add(tab(Ui.t("more.settings")) { SettingsMain(st, version, bump, onNews) })
        add(tab(Ui.t("more.modules")) { ModulesPanel(st, bump) })
        add(tab(Ui.t("more.backup")) { BackupSection(st, bump) })
        add(tab(Ui.t("more.excel")) { CsvPanels(st, bump) })
        if (newsOn) add(tab(Ui.t("more.news")) { Title(Ui.t("news.title")); Line(Ui.t("news.screen")) })
    }
    if (sel >= entries.size) sel = 0
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(Ui.t("nav.more"), color = MainText, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        SubTabs(entries.map { it.first }, sel) { sel = it }
        entries[sel].second()
        Spacer(Modifier.height(90.dp))
    }
}

@Composable
internal fun BackupSection(st: AppState, bump: () -> Unit) {
    var m by remember { mutableStateOf("") }
    BackupPanel(st) { m = it; bump() }
    Msg(m)
}
