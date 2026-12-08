package com.example.xiyu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import coil.compose.AsyncImage
import com.example.xiyu.data.model.RateLimitInfo
import com.example.xiyu.data.model.ThemeMode
import com.example.xiyu.data.model.ThemeSettingsEntity
import com.example.xiyu.data.model.UiDensity
import com.example.xiyu.data.model.UserProfile
import com.example.xiyu.ui.navigation.Screen
import com.example.xiyu.ui.theme.*
import com.example.xiyu.ui.theme.nexora.DarkMode
import com.example.xiyu.ui.theme.nexora.ThemePacks

@Composable
fun Topbar(
    currentUser: UserProfile?,
    rateLimit: RateLimitInfo?,
    currentScreen: String,
    downloadsCount: Int = 0,
    themeSettings: ThemeSettingsEntity = ThemeSettingsEntity(),
    onUpdateThemeSettings: (ThemeSettingsEntity) -> Unit = {},
    onNavigate: (Screen) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    var showThemePopup by remember { mutableStateOf(false) }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .testTag("app_topbar"),
        color = palette.cream.copy(alpha = if (tokens.isGlass) 0.72f else 0.98f),
        tonalElevation = if (tokens.isGlass) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = if (tokens.isCompact) 6.dp else 8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                // Logo & brand title (kruzenlab-uploader by DEV BAGJA)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clickable { onNavigate(Screen.Home) }
                        .testTag("brand_logo")
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(tokens.smallCornerRadius))
                            .background(palette.dark),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "⚡",
                            color = palette.cream,
                            fontSize = 16.sp
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column {
                        Text(
                            text = "kruzenlab-uploader",
                            fontFamily = FontFamily.SansSerif,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = palette.dark
                        )
                        ThinHighlightText(
                            text = "DEV BAGJA · KruzenLab",
                            fontSize = 10.sp,
                            color = palette.rose
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    if (rateLimit != null) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(tokens.smallCornerRadius))
                                .background(palette.cardBg)
                                .border(0.5.dp, palette.border, RoundedCornerShape(tokens.smallCornerRadius))
                                .padding(horizontal = 6.dp, vertical = 3.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "API: ",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Light,
                                    color = palette.rose
                                )
                                Text(
                                    text = "${rateLimit.remaining}/${rateLimit.limit}",
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (rateLimit.remaining < 500) MaterialTheme.colorScheme.error else palette.dark
                                )
                            }
                        }
                    }

                    IconButton(
                        onClick = { showThemePopup = true },
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("topbar_theme_shortcut_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Palette,
                            contentDescription = "Pintasan Tema & Glass UI",
                            tint = palette.accent,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = { onNavigate(Screen.DebugPanel) },
                        modifier = Modifier
                            .size(32.dp)
                            .testTag("topbar_debug_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Tune,
                            contentDescription = "Settings & Debug",
                            tint = if (currentScreen == Screen.DebugPanel.route) palette.dark else palette.rose,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (currentUser != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .border(1.dp, palette.border, RoundedCornerShape(16.dp))
                                .background(palette.cardBg)
                                .clickable { onNavigate(Screen.Login) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("user_profile_chip")
                        ) {
                            if (!currentUser.avatarUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = currentUser.avatarUrl,
                                    contentDescription = "Avatar",
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.AccountCircle,
                                    contentDescription = "User",
                                    tint = palette.rose,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = "@${currentUser.login}",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.dark,
                                maxLines = 1
                            )
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onNavigate(Screen.Login) },
                            shape = RoundedCornerShape(16.dp),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.testTag("sign_in_nav_btn")
                        ) {
                            Text(
                                text = "Login",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.dark
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(if (tokens.isCompact) 4.dp else 6.dp))

            // Scrollable navigation pills including Downloads & CI/CD Monitor
            val scrollState = rememberScrollState()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(scrollState),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                NavTab(
                    icon = Icons.Default.Home,
                    label = "Home",
                    isSelected = currentScreen == Screen.Home.route,
                    onClick = { onNavigate(Screen.Home) },
                    testTag = "nav_home"
                )
                NavTab(
                    icon = Icons.Default.SpaceDashboard,
                    label = "Dashboard",
                    isSelected = currentScreen == Screen.Dashboard.route,
                    onClick = { onNavigate(Screen.Dashboard) },
                    testTag = "nav_dashboard"
                )
                NavTab(
                    icon = Icons.Default.Folder,
                    label = "Files",
                    isSelected = currentScreen == Screen.RepoExplorer.route,
                    onClick = { onNavigate(Screen.RepoExplorer) },
                    testTag = "nav_explorer"
                )
                NavTab(
                    icon = Icons.Default.CloudUpload,
                    label = "Uploader",
                    isSelected = currentScreen == Screen.Upload.route,
                    onClick = { onNavigate(Screen.Upload) },
                    testTag = "nav_uploader"
                )
                NavTab(
                    icon = Icons.Default.PlayCircle,
                    label = "Workflows",
                    isSelected = currentScreen == Screen.WorkflowRelease.route,
                    onClick = { onNavigate(Screen.WorkflowRelease) },
                    testTag = "nav_workflows"
                )
                NavTab(
                    icon = Icons.Default.MonitorHeart,
                    label = "CI/CD Monitor",
                    isSelected = currentScreen == Screen.CiCdMonitor.route,
                    onClick = { onNavigate(Screen.CiCdMonitor) },
                    testTag = "nav_cicd_monitor"
                )
                NavTab(
                    icon = Icons.Default.Download,
                    label = if (downloadsCount > 0) "Downloads ($downloadsCount)" else "Downloads",
                    isSelected = currentScreen == Screen.Downloads.route,
                    onClick = { onNavigate(Screen.Downloads) },
                    testTag = "nav_downloads"
                )
                NavTab(
                    icon = Icons.Default.Tune,
                    label = "Settings",
                    isSelected = currentScreen == Screen.DebugPanel.route,
                    onClick = { onNavigate(Screen.DebugPanel) },
                    testTag = "nav_debug"
                )
            }
        }
    }

    if (showThemePopup) {
        ThemeQuickSwitcherDialog(
            themeSettings = themeSettings,
            onUpdate = onUpdateThemeSettings,
            onOpenStudioPreview = {
                showThemePopup = false
                onNavigate(Screen.Appearance)
            },
            onOpenFullSettings = {
                showThemePopup = false
                onNavigate(Screen.DebugPanel)
            },
            onDismiss = { showThemePopup = false }
        )
    }
}

@Composable
private fun ThemeQuickSwitcherDialog(
    themeSettings: ThemeSettingsEntity,
    onUpdate: (ThemeSettingsEntity) -> Unit,
    onOpenStudioPreview: () -> Unit,
    onOpenFullSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            color = if (tokens.isGlass) palette.cardBg.copy(alpha = 0.94f) else palette.cardBg,
            border = BorderStroke(1.dp, palette.border),
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Palette, contentDescription = null, tint = palette.accent, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "Pintasan Tema & Nexora Glass",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = palette.dark
                        )
                    }
                    IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Tutup", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                    }
                }

                // Nexora 8 Theme Packs
                Text("Paket Tema Nexora (8 Tema)", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ThemePacks.chunked(2).forEach { rowPacks ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowPacks.forEach { pack ->
                                val selected = themeSettings.nexoraEnabled && themeSettings.nexoraThemeId == pack.id.name
                                Surface(
                                    onClick = {
                                        onUpdate(
                                            themeSettings.copy(
                                                nexoraEnabled = true,
                                                nexoraThemeId = pack.id.name
                                            )
                                        )
                                    },
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    color = if (selected) palette.dark else palette.palePink.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, if (selected) pack.accent else palette.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_nexora_${pack.id.name.lowercase()}")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(9.dp)
                                                .clip(CircleShape)
                                                .background(pack.accent)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = pack.name,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (selected) palette.cream else palette.dark,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Nexora DarkMode selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        DarkMode.SYSTEM to "Sistem",
                        DarkMode.LIGHT to "Terang",
                        DarkMode.DARK to "Gelap"
                    ).forEach { (dm, label) ->
                        val selected = themeSettings.nexoraEnabled && themeSettings.nexoraDarkMode == dm.name
                        Surface(
                            onClick = {
                                onUpdate(
                                    themeSettings.copy(
                                        nexoraEnabled = true,
                                        nexoraDarkMode = dm.name
                                    )
                                )
                            },
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            color = if (selected) palette.accent else palette.palePink.copy(alpha = 0.65f),
                            border = BorderStroke(1.dp, palette.border),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) Color.White else palette.dark
                                )
                            }
                        }
                    }
                }

                Button(
                    onClick = onOpenStudioPreview,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.accent, contentColor = Color.White),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("open_nexora_studio_btn")
                ) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Studio & Demo Preview 8 Tema", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }

                // Classic Kruzen Theme modes preserved
                Text("Preset Klasik Kruzen", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                val themeModes = listOf(
                    ThemeMode.DEFAULT_BRAND to "Bawaan",
                    ThemeMode.LIGHT to "Light",
                    ThemeMode.DARK to "Dark",
                    ThemeMode.AMOLED_BLACK to "AMOLED",
                    ThemeMode.GLASS_LIGHT to "Glass Light",
                    ThemeMode.GLASS_DARK to "Glass Dark",
                    ThemeMode.GLASS_AURORA to "Glass Aurora",
                    ThemeMode.SYSTEM to "Sistem"
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    themeModes.chunked(2).forEach { rowModes ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowModes.forEach { (mode, label) ->
                                val selected = !themeSettings.nexoraEnabled && themeSettings.themeMode == mode
                                Surface(
                                    onClick = { onUpdate(themeSettings.copy(nexoraEnabled = false, themeMode = mode)) },
                                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                                    color = if (selected) palette.dark else palette.palePink.copy(alpha = 0.7f),
                                    border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("quick_theme_${mode.name.lowercase()}")
                                ) {
                                    Text(
                                        text = label,
                                        fontSize = 11.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) palette.cream else palette.dark,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // Accent swatches
                Text("Warna Aksen Cepat", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                val accentSwatches = listOf(
                    "" to "Default",
                    "#C8A86B" to "Gold",
                    "#3B82F6" to "Blue",
                    "#10B981" to "Emerald",
                    "#EC4899" to "Pink",
                    "#8B5CF6" to "Violet"
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    accentSwatches.forEach { (hex, label) ->
                        val selected = themeSettings.customAccentHex.equals(hex, ignoreCase = true)
                        val swatchColor = parseHexColorOrNull(hex) ?: palette.accent
                        Surface(
                            onClick = { onUpdate(themeSettings.copy(customAccentHex = hex)) },
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            color = if (selected) palette.dark else palette.palePink,
                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                            ) {
                                if (hex.isNotBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                    )
                                    Spacer(modifier = Modifier.width(5.dp))
                                }
                                Text(
                                    text = label,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) palette.cream else palette.dark
                                )
                            }
                        }
                    }
                }

                // Corner radius
                Text("Radius Sudut Kartu", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(8, 14, 20, 26).forEach { radius ->
                        val selected = themeSettings.cornerRadiusDp == radius
                        Surface(
                            onClick = { onUpdate(themeSettings.copy(cornerRadiusDp = radius)) },
                            shape = RoundedCornerShape(radius.dp.coerceAtMost(14.dp)),
                            color = if (selected) palette.dark else palette.palePink,
                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 6.dp)) {
                                Text(
                                    text = "${radius}dp",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) palette.cream else palette.dark
                                )
                            }
                        }
                    }
                }

                // UI Density
                Text("Kepadatan Tampilan", fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = palette.dark)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(UiDensity.COMPACT to "Compact", UiDensity.NYAMAN to "Nyaman").forEach { (density, label) ->
                        val selected = themeSettings.uiDensity == density
                        Surface(
                            onClick = { onUpdate(themeSettings.copy(uiDensity = density)) },
                            shape = RoundedCornerShape(tokens.smallCornerRadius),
                            color = if (selected) palette.dark else palette.palePink,
                            border = BorderStroke(1.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(contentAlignment = Alignment.Center, modifier = Modifier.padding(vertical = 7.dp)) {
                                Text(
                                    text = label,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (selected) palette.cream else palette.dark
                                )
                            }
                        }
                    }
                }

                HorizontalDivider(color = palette.border)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { onUpdate(ThemeSettingsEntity()) }
                    ) {
                        Text("Reset Default", fontSize = 11.sp, color = palette.error)
                    }
                    Button(
                        onClick = onOpenFullSettings,
                        shape = RoundedCornerShape(tokens.smallCornerRadius),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.dark)
                    ) {
                        Text("Kustomisasi Lengkap", fontSize = 11.sp, color = palette.cream)
                    }
                }
            }
        }
    }
}

@Composable
private fun NavTab(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    val bgColor = if (isSelected) palette.dark else palette.cardBg.copy(alpha = if (tokens.isGlass) 0.7f else 0.85f)
    val contentColor = if (isSelected) palette.cream else palette.dark
    val borderStroke = if (isSelected) null else 1.dp

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(tokens.smallCornerRadius),
        color = bgColor,
        border = if (borderStroke != null) BorderStroke(borderStroke, palette.border) else null,
        modifier = modifier
            .height(if (tokens.isCompact) 31.dp else 34.dp)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isSelected) palette.accent else palette.rose,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = label,
                fontSize = 11.sp,
                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                color = contentColor,
                maxLines = 1
            )
        }
    }
}
