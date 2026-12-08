package com.nexoracloud.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.ui.components.staggerIn
import com.nexoracloud.app.ui.theme.DarkMode
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.ui.theme.ThemePack
import com.nexoracloud.app.ui.theme.ThemePacks
import kotlin.math.roundToInt

@Composable
private fun Title(text: String) = Text(
    text, color = Nx.tokens.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp,
    modifier = Modifier.padding(start = 6.dp, top = 20.dp, bottom = 8.dp),
)

@Composable
private fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit) {
    val t = Nx.tokens
    GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape, strong = true) {
        Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEach { (value, label) ->
                val sel = value == selected
                Box(
                    Modifier.weight(1f).height(42.dp).clip(CircleShape)
                        .background(if (sel) t.accent else Color.Transparent)
                        .pressable { onSelect(value) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(label, color = if (sel) Color.White else t.palette.text, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ThemeTile(pack: ThemePack, selected: Boolean, dark: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val t = Nx.tokens
    val p = if (dark) pack.dark else pack.light
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(shape)
            .background(t.palette.surface.copy(alpha = 0.55f))
            .border(if (selected) 2.dp else 1.dp, if (selected) t.accent else Color.White.copy(alpha = 0.35f), shape)
            .pressable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(70.dp).clip(RoundedCornerShape(16.dp)).drawBehind {
                drawRect(p.bg)
                fun blob(c: Color, x: Float, y: Float, r: Float) = drawCircle(
                    Brush.radialGradient(listOf(c, Color.Transparent), Offset(x, y), r), r, Offset(x, y),
                )
                blob(p.mesh1, size.width * 0.15f, size.height * 0.1f, size.width * 0.6f)
                blob(p.mesh2, size.width * 0.9f, size.height * 0.3f, size.width * 0.6f)
                blob(p.mesh3, size.width * 0.4f, size.height, size.width * 0.7f)
                val pillH = size.height * 0.28f
                drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(size.width * 0.08f, size.height - pillH - 8f), Size(size.width * 0.84f, pillH), CornerRadius(pillH))
                drawRoundRect(pack.accent, Offset(size.width * 0.12f, size.height - pillH - 8f + pillH * 0.25f), Size(size.width * 0.2f, pillH * 0.5f), CornerRadius(pillH))
            },
        )
        Text(pack.name, color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp, start = 4.dp))
        Text(pack.tagline, color = t.palette.muted, fontSize = 11.sp, maxLines = 1, modifier = Modifier.padding(start = 4.dp))
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, index: Int) {
    GlassSurface(Modifier.fillMaxWidth().staggerIn(index), shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Nx.tokens.palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

@Composable
fun AppearanceScreen(settings: SettingsStore, padding: PaddingValues, onBack: () -> Unit) {
    val t = Nx.tokens
    Column(Modifier.verticalScroll(rememberScrollState())) {
        ScreenHeader("Tampilan & Nuansa", onBack)
        Column(Modifier.padding(horizontal = 14.dp).padding(bottom = padding.calculateBottomPadding())) {
            Title("Mode")
            Segmented(
                listOf(DarkMode.SYSTEM to "Sistem", DarkMode.LIGHT to "Terang", DarkMode.DARK to "Gelap"),
                settings.darkMode, settings::setDarkMode,
            )

            Title("Paket Tema")
            ThemePacks.chunked(2).forEachIndexed { row, pair ->
                Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    pair.forEachIndexed { col, pack ->
                        ThemeTile(
                            pack, pack.id == settings.themeId, t.isDark,
                            onClick = { settings.setTheme(pack.id) },
                            modifier = Modifier.weight(1f).staggerIn(row * 2 + col),
                        )
                    }
                }
            }

            Title("Animasi & Gerak")
            Segmented(
                listOf(MotionLevel.PREMIUM to "Premium", MotionLevel.CALM to "Tenang", MotionLevel.OFF to "Mati"),
                settings.motion, settings::setMotion,
            )
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToggleRow("Latar cair beranimasi", settings.animatedBg, settings::setAnimatedBg, 0)
                ToggleRow("Label pada navigasi bawah", settings.navLabels, settings::setNavLabels, 1)
            }

            Title("Galeri")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text("Kolom grid: ${settings.gridColumns}", color = t.palette.text, fontWeight = FontWeight.SemiBold)
                    Slider(
                        value = settings.gridColumns.toFloat(), onValueChange = { settings.setGridColumns(it.roundToInt()) },
                        valueRange = 2f..5f, steps = 2,
                    )
                    Text("Transparansi kaca: ${(settings.cardAlpha * 100).roundToInt()}%", color = t.palette.text, fontWeight = FontWeight.SemiBold)
                    Slider(value = settings.cardAlpha, onValueChange = settings::setCardAlpha, valueRange = 0.3f..0.95f)
                }
            }
        }
    }
}
