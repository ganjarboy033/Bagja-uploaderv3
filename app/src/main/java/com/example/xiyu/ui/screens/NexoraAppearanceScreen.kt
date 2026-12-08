package com.example.xiyu.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.xiyu.ui.components.nexora.EmptyState
import com.example.xiyu.ui.components.nexora.FloatingNav
import com.example.xiyu.ui.components.nexora.GlassField
import com.example.xiyu.ui.components.nexora.GlassSurface
import com.example.xiyu.ui.components.nexora.GlassTopBar
import com.example.xiyu.ui.components.nexora.PrimaryButton
import com.example.xiyu.ui.components.nexora.Tab
import com.example.xiyu.ui.components.nexora.groupShape
import com.example.xiyu.ui.components.nexora.pressable
import com.example.xiyu.ui.components.nexora.staggerIn
import com.example.xiyu.ui.theme.nexora.DarkMode
import com.example.xiyu.ui.theme.nexora.MotionLevel
import com.example.xiyu.ui.theme.nexora.NexoraThemeController
import com.example.xiyu.ui.theme.nexora.Nx
import com.example.xiyu.ui.theme.nexora.ThemePack
import com.example.xiyu.ui.theme.nexora.ThemePacks
import kotlin.math.roundToInt

private enum class AppearanceTab(val label: String) {
    STUDIO("Studio Tema"),
    PREVIEW("Demo Komponen"),
}

@Composable
private fun SectionTitle(text: String) = Text(
    text = text,
    color = Nx.tokens.palette.text,
    fontWeight = FontWeight.ExtraBold,
    fontSize = 15.sp,
    modifier = Modifier.padding(start = 6.dp, top = 18.dp, bottom = 8.dp),
)

@Composable
private fun <T> NexoraSegmented(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    testTagPrefix: String = "nx_seg",
) {
    val t = Nx.tokens
    GlassSurface(Modifier.fillMaxWidth(), shape = CircleShape, strong = true) {
        Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            options.forEachIndexed { idx, (value, label) ->
                val sel = value == selected
                Box(
                    Modifier
                        .weight(1f)
                        .height(42.dp)
                        .clip(CircleShape)
                        .background(if (sel) t.accent else Color.Transparent)
                        .pressable { onSelect(value) }
                        .testTag("${testTagPrefix}_$idx"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label,
                        color = if (sel) Color.White else t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ThemeTile(
    pack: ThemePack,
    selected: Boolean,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val t = Nx.tokens
    val p = if (dark) pack.dark else pack.light
    val shape = RoundedCornerShape(22.dp)
    Column(
        modifier
            .clip(shape)
            .background(t.palette.surface.copy(alpha = 0.55f))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) t.accent else Color.White.copy(alpha = 0.35f),
                shape = shape,
            )
            .pressable(onClick = onClick)
            .padding(8.dp)
            .testTag("nx_theme_tile_${pack.id.name.lowercase()}"),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(70.dp)
                .clip(RoundedCornerShape(16.dp))
                .drawBehind {
                    drawRect(p.bg)
                    fun blob(c: Color, x: Float, y: Float, r: Float) = drawCircle(
                        Brush.radialGradient(listOf(c, Color.Transparent), Offset(x, y), r),
                        r,
                        Offset(x, y),
                    )
                    blob(p.mesh1, size.width * 0.15f, size.height * 0.1f, size.width * 0.6f)
                    blob(p.mesh2, size.width * 0.9f, size.height * 0.3f, size.width * 0.6f)
                    blob(p.mesh3, size.width * 0.4f, size.height, size.width * 0.7f)
                    val pillH = size.height * 0.28f
                    drawRoundRect(
                        Color.White.copy(alpha = 0.45f),
                        Offset(size.width * 0.08f, size.height - pillH - 8f),
                        Size(size.width * 0.84f, pillH),
                        CornerRadius(pillH),
                    )
                    drawRoundRect(
                        pack.accent,
                        Offset(size.width * 0.12f, size.height - pillH - 8f + pillH * 0.25f),
                        Size(size.width * 0.2f, pillH * 0.5f),
                        CornerRadius(pillH),
                    )
                },
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, start = 4.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = pack.name,
                color = t.palette.text,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = "Aktif",
                    tint = t.accent,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        Text(
            text = pack.tagline,
            color = t.palette.muted,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
        )
    }
}

@Composable
private fun NexoraToggleRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    index: Int,
) {
    GlassSurface(Modifier.fillMaxWidth().staggerIn(index), shape = RoundedCornerShape(20.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, color = Nx.tokens.palette.text, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
}

/**
 * Reusable Appearance & 8-Theme Preview/Demo screen powered purely by [NexoraThemeController] and [Nx.tokens].
 * Includes live theme switching, mode & motion tuning, and an interactive component sandbox.
 */
@Composable
fun NexoraAppearanceScreen(
    controller: NexoraThemeController,
    nexoraBridgeEnabled: Boolean,
    onToggleNexoraBridge: (Boolean) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler { onBack() }

    val t = Nx.tokens
    val s = controller.settings
    var activeTab by remember { mutableStateOf(AppearanceTab.STUDIO) }
    var previewNavTab by remember { mutableStateOf(Tab.PHOTOS) }
    var demoFieldText by remember { mutableStateOf("") }
    var demoLoading by remember { mutableStateOf(false) }
    var demoFeedback by remember { mutableStateOf("Ketuk komponen untuk menguji animasi & feedback.") }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("nexora_appearance_screen"),
    ) {
        // Header bar inside GlassSurface
        GlassSurface(
            modifier = Modifier.fillMaxWidth(),
            shape = CircleShape,
            strong = true,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag("nexora_appearance_back_btn"),
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Kembali",
                        tint = t.palette.text,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Tampilan & Nuansa Nexora",
                        color = t.palette.text,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${t.pack.name} · ${if (t.isDark) "Gelap" else "Terang"} · Radius ${t.pack.radiusDp}dp",
                        color = t.palette.muted,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(t.accent.copy(alpha = 0.18f))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                ) {
                    Text(
                        text = if (nexoraBridgeEnabled) "Aktif" else "Klasik",
                        color = t.accent,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        // Studio vs Live Demo Preview switcher
        NexoraSegmented(
            options = listOf(
                AppearanceTab.STUDIO to "Studio Tema (8 Paket)",
                AppearanceTab.PREVIEW to "Demo & Sandbox UI",
            ),
            selected = activeTab,
            onSelect = { activeTab = it },
            testTagPrefix = "nx_tab",
        )

        if (activeTab == AppearanceTab.STUDIO) {
            // Host bridge toggle
            Spacer(modifier = Modifier.height(10.dp))
            NexoraToggleRow(
                label = "Terapkan tema Nexora & Mesh ke seluruh layar",
                checked = nexoraBridgeEnabled,
                onChange = onToggleNexoraBridge,
                index = 0,
            )

            SectionTitle("Mode")
            NexoraSegmented(
                options = listOf(
                    DarkMode.SYSTEM to "Sistem",
                    DarkMode.LIGHT to "Terang",
                    DarkMode.DARK to "Gelap",
                ),
                selected = s.darkMode,
                onSelect = controller::setDarkMode,
                testTagPrefix = "nx_mode",
            )

            SectionTitle("Paket Tema (8 Tema Asli)")
            ThemePacks.chunked(2).forEachIndexed { row, pair ->
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    pair.forEachIndexed { col, pack ->
                        ThemeTile(
                            pack = pack,
                            selected = pack.id == s.themeId,
                            dark = t.isDark,
                            onClick = {
                                if (!nexoraBridgeEnabled) onToggleNexoraBridge(true)
                                controller.setTheme(pack.id)
                            },
                            modifier = Modifier.weight(1f).staggerIn(row * 2 + col),
                        )
                    }
                }
            }

            SectionTitle("Animasi & Gerak")
            NexoraSegmented(
                options = listOf(
                    MotionLevel.PREMIUM to "Premium",
                    MotionLevel.CALM to "Tenang",
                    MotionLevel.OFF to "Mati",
                ),
                selected = s.motion,
                onSelect = controller::setMotion,
                testTagPrefix = "nx_motion",
            )
            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                NexoraToggleRow("Latar cair beranimasi", s.animatedBg, controller::setAnimatedBg, 0)
                NexoraToggleRow("Label pada navigasi bawah", s.navLabels, controller::setNavLabels, 1)
            }

            SectionTitle("Transparansi & Tata Letak")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    Text(
                        text = "Kolom grid: ${s.gridColumns}",
                        color = t.palette.text,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Slider(
                        value = s.gridColumns.toFloat(),
                        onValueChange = { controller.setGridColumns(it.roundToInt()) },
                        valueRange = 2f..5f,
                        steps = 2,
                    )
                    Text(
                        text = "Transparansi kaca: ${(s.cardAlpha * 100).roundToInt()}%",
                        color = t.palette.text,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Slider(
                        value = s.cardAlpha,
                        onValueChange = controller::setCardAlpha,
                        valueRange = 0.30f..0.95f,
                    )
                }
            }
        } else {
            // Interactive Preview & Demo Screen for testing all 8 themes + Light/Dark modes + components
            SectionTitle("Penguji Tema & Mode Cepat")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ThemePacks.forEach { pack ->
                    val active = pack.id == s.themeId
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (active) pack.accent else t.palette.surface.copy(alpha = 0.72f))
                            .border(1.dp, if (active) Color.White.copy(alpha = 0.7f) else t.palette.muted.copy(alpha = 0.25f), CircleShape)
                            .pressable {
                                if (!nexoraBridgeEnabled) onToggleNexoraBridge(true)
                                controller.setTheme(pack.id)
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp)
                            .testTag("nx_preview_chip_${pack.id.name.lowercase()}"),
                    ) {
                        Text(
                            text = pack.name,
                            color = if (active) Color.White else t.palette.text,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            NexoraSegmented(
                options = listOf(
                    DarkMode.SYSTEM to "Sistem",
                    DarkMode.LIGHT to "Terang",
                    DarkMode.DARK to "Gelap",
                ),
                selected = s.darkMode,
                onSelect = controller::setDarkMode,
                testTagPrefix = "nx_preview_mode",
            )

            SectionTitle("Token Palet Aktif (${t.pack.name})")
            GlassSurface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(t.radius)) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(t.pack.tagline, color = t.palette.muted, fontSize = 12.sp)
                    val swatches = listOf(
                        "BG" to t.palette.bg,
                        "Surface" to t.palette.surface,
                        "Variant" to t.palette.variant,
                        "Accent" to t.accent,
                        "Mesh 1" to t.palette.mesh1,
                        "Mesh 2" to t.palette.mesh2,
                        "Mesh 3" to t.palette.mesh3,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        swatches.forEach { (name, color) ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(color)
                                        .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape),
                                )
                                Text(name, color = t.palette.muted, fontSize = 10.sp, modifier = Modifier.padding(top = 3.dp))
                            }
                        }
                    }
                }
            }

            SectionTitle("GlassTopBar & Status Feedback")
            GlassTopBar(
                onSearch = { demoFeedback = "GlassTopBar diketuk (pencarian cepat)" },
                onProfile = { demoFeedback = "Avatar profil Nexora diketuk" },
                placeholder = "Cari berkas atau tema...",
                avatarLabel = "N",
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(demoFeedback, color = t.palette.muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 6.dp))

            SectionTitle("GlassField & PrimaryButton")
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassField(
                    value = demoFieldText,
                    onValueChange = { demoFieldText = it },
                    label = "Contoh Input Liquid Glass",
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PrimaryButton(
                        text = if (demoLoading) "Memuat..." else "Tombol Utama",
                        loading = demoLoading,
                        onClick = {
                            demoLoading = !demoLoading
                            demoFeedback = "PrimaryButton ditekan (${t.pack.name})"
                        },
                        modifier = Modifier.weight(1f),
                    )
                    PrimaryButton(
                        text = "Tombol Tonal",
                        tonal = true,
                        onClick = {
                            demoLoading = false
                            demoFeedback = "PrimaryButton tonal ditekan"
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            SectionTitle("Grup Lavender (groupShape)")
            val sampleRows = listOf(
                Triple(Icons.Rounded.Palette, "Tema Aktif: ${t.pack.name}", "Corner radius ${t.pack.radiusDp}dp"),
                Triple(Icons.Rounded.AutoAwesome, "Motion: ${s.motion.name}", if (s.animatedBg) "Mesh bergerak aktif" else "Mesh statis"),
                Triple(Icons.Rounded.Visibility, "Alpha Kartu: ${(s.cardAlpha * 100).roundToInt()}%", "Grid ${s.gridColumns} kolom"),
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                sampleRows.forEachIndexed { idx, (icon, title, sub) ->
                    GlassSurface(
                        modifier = Modifier.fillMaxWidth().staggerIn(idx),
                        shape = groupShape(idx, sampleRows.size),
                        onClick = { demoFeedback = "Item grup #$idx: $title" },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(icon, contentDescription = null, tint = t.accent, modifier = Modifier.size(22.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(title, color = t.palette.text, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                Text(sub, color = t.palette.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            SectionTitle("FloatingNav Melayang")
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                FloatingNav(
                    current = previewNavTab,
                    showLabels = s.navLabels,
                    onSelect = {
                        previewNavTab = it
                        demoFeedback = "Tab melayang dipilih: ${it.label}"
                    },
                )
            }

            SectionTitle("EmptyState Kaca")
            Box(modifier = Modifier.fillMaxWidth().height(290.dp)) {
                EmptyState(
                    icon = Icons.Rounded.CloudDone,
                    title = "Siap Digunakan",
                    message = "Komponen EmptyState beradaptasi otomatis pada 8 paket tema dan mode terang/gelap.",
                    actionLabel = "Uji Aksi",
                    onAction = { demoFeedback = "Aksi EmptyState dipicu!" },
                )
            }
        }

        Spacer(modifier = Modifier.height(28.dp))
    }
}
