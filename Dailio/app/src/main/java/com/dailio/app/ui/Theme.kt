package com.dailio.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Design tokens and chart pieces. Everything here is drawn with Compose only (no chart library). Rows mirror automatically in RTL. */
internal object Dt {
    val Border = Color(0xFF22304D)
    val CardHi = Color(0xFF16233F)
    val Blue = Color(0xFF3B82F6)
    val Violet = Color(0xFFA78BFA)
    val Teal = Color(0xFF2DD4BF)
    val Amber = Color(0xFFF6B756)
    val Bar2 = Color(0xFF2F6BB5)
    val donut = listOf(Cyan, Blue, Violet, Teal, Amber)
}

@Composable
internal fun DCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        modifier.clip(shape).background(PanelBg, shape).border(1.dp, Dt.Border, shape)
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp), content = content,
    )
}

@Composable
internal fun SubTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        labels.forEachIndexed { i, l ->
            val on = i == selected
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) Color(0xFF0B3A4A) else Color.Transparent)
                    .border(1.dp, if (on) Cyan else Dt.Border, RoundedCornerShape(50)).clickable { onSelect(i) }
                    .padding(horizontal = 14.dp, vertical = 8.dp).semantics { contentDescription = "tab:$l" },
            ) { Text(l, color = if (on) Cyan else Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium) }
        }
    }
}

@Composable
internal fun Pill(text: String, color: Color = Cyan) {
    Box(Modifier.clip(RoundedCornerShape(50)).border(1.dp, color.copy(alpha = 0.6f), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp)) {
        Text(text, color = color, fontSize = 12.sp)
    }
}

/** Ring progress 0..1 with an optional centre label. */
@Composable
internal fun Ring(progress: Float, color: Color, size: Dp = 44.dp, stroke: Dp = 5.dp, label: String = "") {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = stroke.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            drawArc(Color(0xFF22304D), 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
            drawArc(color, -90f, 360f * progress.coerceIn(0f, 1f), false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        if (label.isNotEmpty()) Text(label, color = MainText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
    }
}

/** Donut from weights. Segment order follows the list. */
@Composable
internal fun Donut(weights: List<Float>, size: Dp = 110.dp) {
    val total = weights.sum().coerceAtLeast(0.0001f)
    Canvas(Modifier.size(size).semantics { contentDescription = "chart:donut" }) {
        val w = this.size.width * 0.2f
        val arcSize = Size(this.size.width - w, this.size.height - w)
        var start = -90f
        weights.forEachIndexed { i, v ->
            val sweep = 360f * v / total
            drawArc(Dt.donut[i % Dt.donut.size], start, (sweep - 2f).coerceAtLeast(0.5f), false, Offset(w / 2, w / 2), arcSize, style = Stroke(w))
            start += sweep
        }
    }
}

/** Paired bars (previous periods in blue, newest in cyan). Values are non-negative. */
@Composable
internal fun BarsChart(values: List<Long>, labels: List<String>, height: Dp = 64.dp) {
    val max = (values.maxOrNull() ?: 0L).coerceAtLeast(1L)
    Row(Modifier.fillMaxWidth().semantics { contentDescription = "chart:bars" }, horizontalArrangement = Arrangement.SpaceEvenly) {
        values.forEachIndexed { i, v ->
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.height(height).width(34.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(Modifier.fillMaxWidth().fillMaxHeight((v.toFloat() / max).coerceIn(0.04f, 1f))
                        .background(if (i == values.lastIndex) Cyan else Dt.Bar2, RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp)))
                }
                Text(labels.getOrElse(i) { "" }, color = Muted, fontSize = 11.sp)
            }
        }
    }
}

/** Thin line chart of cumulative values (oldest first). */
@Composable
internal fun LineChart(points: List<Long>, height: Dp = 56.dp) {
    Canvas(Modifier.fillMaxWidth().height(height).semantics { contentDescription = "chart:line" }) {
        if (points.size < 2) return@Canvas
        val max = points.max().coerceAtLeast(1L).toFloat()
        val stepX = size.width / (points.size - 1)
        val path = Path()
        points.forEachIndexed { i, v ->
            val x = i * stepX; val y = size.height - (v / max) * (size.height - 4f) - 2f
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fill = Path().apply { addPath(path); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(Cyan.copy(alpha = 0.35f), Color.Transparent)))
        drawPath(path, Cyan, style = Stroke(3f, cap = StrokeCap.Round))
    }
}

@Composable
internal fun AiButton(onClick: () -> Unit) {
    val desc = Ui.t("nav.ai")
    Box(Modifier.requiredSize(56.dp).clip(CircleShape)
        .background(Brush.linearGradient(listOf(Color(0xFF7CF2FF), Color(0xFF1AA8D8))), CircleShape)
        .clickable { onClick() }.semantics { contentDescription = desc }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(26.dp)) {
            val c = center; val r = size.minDimension / 2f; val k = r * .28f
            val p = Path().apply {
                moveTo(c.x, c.y-r)
                quadraticBezierTo(c.x+k*.35f,c.y-k*.35f,c.x+r,c.y)
                quadraticBezierTo(c.x+k*.35f,c.y+k*.35f,c.x,c.y+r)
                quadraticBezierTo(c.x-k*.35f,c.y+k*.35f,c.x-r,c.y)
                quadraticBezierTo(c.x-k*.35f,c.y-k*.35f,c.x,c.y-r); close()
            }
            drawPath(p,Navy)
        }
    }
}

internal enum class Nav(val key: String, val icon: ImageVector) {
    HOME("nav.home", Icons.Filled.Home), FINANCE("nav.finance", Icons.Filled.AccountBalanceWallet),
    PLANNER("nav.planner", Icons.Filled.CalendarMonth), MORE("nav.more", Icons.Filled.MoreHoriz)
}

@Composable
internal fun BottomNav(selected: Nav, onSelect: (Nav) -> Unit, onAi: () -> Unit) {
    val shape = RoundedCornerShape(28.dp)
    Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
    Box(Modifier.matchParentSize().background(Color(0xFF0E1730), shape).border(1.dp, Dt.Border, shape))
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        fun slot(n: Nav): @Composable RowScope.() -> Unit = {
            val on = n == selected
            Column(Modifier.weight(1f).clip(RoundedCornerShape(16.dp)).clickable { onSelect(n) }.padding(vertical = 4.dp).semantics { contentDescription = "nav:${n.name}" },
                horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(n.icon, null, tint = if (on) Cyan else Muted, modifier = Modifier.size(22.dp))
                Text(Ui.t(n.key), color = if (on) Cyan else Muted, fontSize = 11.sp, maxLines = 1)
            }
        }
        slot(Nav.HOME)(this); slot(Nav.FINANCE)(this)
        Box(Modifier.weight(1f).height(40.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.offset(y = (-12).dp)) { AiButton(onAi) }
        }
        slot(Nav.PLANNER)(this); slot(Nav.MORE)(this)
    }
    }
}
