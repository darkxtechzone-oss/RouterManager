package com.darkx.routermanager.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0A0E1A); val SurfaceC = Color(0xFF121829); val Blue = Color(0xFF3B82F6); val Cyan = Color(0xFF38BDF8)
val Green = Color(0xFF22C55E); val Red = Color(0xFFEF4444); val Amber = Color(0xFFF59E0B); val Muted = Color(0xFF8A94AD)
val BgBrush = Brush.verticalGradient(listOf(Color(0xFF111C3F), Bg))

@Composable fun RmTheme(content: @Composable () -> Unit) = MaterialTheme(
    colorScheme = darkColorScheme(primary = Blue, secondary = Cyan, background = Bg, surface = SurfaceC, onSurface = Color(0xFFE5E9F5)),
    content = content
)

@Composable fun GlassCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(
    modifier.clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(Color(0x1FFFFFFF), Color(0x0AFFFFFF))))
        .border(1.dp, Color(0x26FFFFFF), RoundedCornerShape(20.dp)).padding(16.dp), content = content
)

@Composable fun Stat(label: String, value: String, color: Color, modifier: Modifier = Modifier) = GlassCard(modifier) {
    Text(label, color = Muted, fontSize = 12.sp)
    Text(value, color = color, fontSize = 28.sp, fontWeight = FontWeight.Bold)
}

@Composable fun Chip(text: String, color: Color) = Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
    modifier = Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.15f)).padding(horizontal = 10.dp, vertical = 3.dp))

@Composable fun Empty(title: String, sub: String) = Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.SemiBold); Spacer(Modifier.height(6.dp)); Text(sub, color = Muted, fontSize = 13.sp)
}
@Composable fun Loading() = Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
@Composable fun KV(k: String, v: String) = Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(k, color = Muted, fontSize = 13.sp); Text(v, fontSize = 13.sp)
}
