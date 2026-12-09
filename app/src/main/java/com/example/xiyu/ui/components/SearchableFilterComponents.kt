package com.example.xiyu.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.example.xiyu.ui.theme.LocalKruzenPalette
import com.example.xiyu.ui.theme.LocalKruzenUiTokens

@Composable
fun <T> SearchableDropdownDialog(
    expanded: Boolean,
    title: String,
    items: List<T>,
    selectedItem: T?,
    itemLabel: (T) -> String,
    itemSubtitle: ((T) -> String?)? = null,
    itemBadge: ((T) -> String?)? = null,
    onSelect: (T) -> Unit,
    onDismiss: () -> Unit,
    searchPlaceholder: String = "🔍 Cari...",
    emptyText: String = "Tidak ada hasil yang cocok.",
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false
) {
    if (!expanded) return

    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    var searchQuery by remember(expanded) { mutableStateOf("") }

    val filteredItems = remember(items, searchQuery) {
        val q = searchQuery.trim()
        if (q.isEmpty()) items
        else items.filter { item ->
            itemLabel(item).contains(q, ignoreCase = true) ||
                (itemSubtitle?.invoke(item)?.contains(q, ignoreCase = true) == true)
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(tokens.cardCornerRadius),
            color = if (tokens.isGlass) palette.cardBg.copy(alpha = 0.94f) else palette.cardBg,
            border = BorderStroke(1.dp, palette.border),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 480.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = title,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = palette.dark,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (onRefresh != null) {
                            RefreshIconButton(
                                isRefreshing = isRefreshing,
                                onClick = onRefresh,
                                contentDescription = "Refresh Daftar Repositori",
                                tint = palette.rose,
                                iconSize = 18.dp,
                                modifier = Modifier.testTag("searchable_dropdown_refresh_btn")
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Tutup", tint = palette.textMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text(searchPlaceholder, fontSize = 12.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp)) },
                    trailingIcon = {
                        if (searchQuery.isNotEmpty()) {
                            IconButton(onClick = { searchQuery = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Default.Close, contentDescription = "Bersihkan Pencarian", tint = palette.textMuted, modifier = Modifier.size(15.dp))
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(tokens.smallCornerRadius),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("searchable_dropdown_input")
                )

                if (isRefreshing) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp),
                        color = palette.rose,
                        trackColor = palette.palePink
                    )
                }

                if (filteredItems.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        ThinHighlightText(emptyText, color = palette.textMuted)
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(filteredItems) { item ->
                            val isSelected = item == selectedItem
                            val subtitle = itemSubtitle?.invoke(item)
                            val badge = itemBadge?.invoke(item)

                            Surface(
                                onClick = {
                                    onSelect(item)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(tokens.smallCornerRadius),
                                color = if (isSelected) palette.palePink else Color.Transparent,
                                border = if (isSelected) BorderStroke(0.75.dp, palette.rose) else null,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 10.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text(
                                                text = itemLabel(item),
                                                fontSize = 13.sp,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                color = palette.dark,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier.weight(1f, fill = false)
                                            )
                                            if (!badge.isNullOrBlank()) {
                                                ThinHighlightBadge(badge, badgeColor = palette.rose)
                                            }
                                        }
                                        if (!subtitle.isNullOrBlank()) {
                                            ThinHighlightText(subtitle, fontSize = 10.sp, color = palette.textMuted, maxLines = 1)
                                        }
                                    }
                                    if (isSelected) {
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Icon(Icons.Default.Check, contentDescription = "Terpilih", tint = palette.rose, modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun <T> SearchableDropdownField(
    title: String,
    items: List<T>,
    selectedItem: T?,
    selectedDisplayText: String,
    itemLabel: (T) -> String,
    itemSubtitle: ((T) -> String?)? = null,
    itemBadge: ((T) -> String?)? = null,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    containerColor: Color? = null,
    searchPlaceholder: String = "🔍 Cari...",
    testTagName: String? = null,
    onRefresh: (() -> Unit)? = null,
    isRefreshing: Boolean = false
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current
    var expanded by remember { mutableStateOf(false) }

    Surface(
        onClick = { expanded = true },
        shape = RoundedCornerShape(tokens.smallCornerRadius),
        color = containerColor ?: palette.cardBg,
        border = BorderStroke(1.dp, palette.border),
        modifier = modifier.let { m -> if (testTagName != null) m.testTag(testTagName) else m }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = if (tokens.isCompact) 8.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                if (leadingIcon != null) {
                    Icon(leadingIcon, contentDescription = null, tint = palette.rose, modifier = Modifier.size(17.dp))
                    Spacer(modifier = Modifier.width(7.dp))
                }
                Text(
                    text = selectedDisplayText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.dark,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(Icons.Default.ArrowDropDown, contentDescription = "Buka Pilihan", tint = palette.dark, modifier = Modifier.size(20.dp))
        }
    }

    SearchableDropdownDialog(
        expanded = expanded,
        title = title,
        items = items,
        selectedItem = selectedItem,
        itemLabel = itemLabel,
        itemSubtitle = itemSubtitle,
        itemBadge = itemBadge,
        onSelect = onSelect,
        onDismiss = { expanded = false },
        searchPlaceholder = searchPlaceholder,
        onRefresh = onRefresh,
        isRefreshing = isRefreshing
    )
}

@Composable
fun ListSearchAndFilterBar(
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    searchPlaceholder: String,
    filterOptions: List<Pair<String, String>>, // key to label
    selectedFilterKey: String,
    onSelectFilterKey: (String) -> Unit,
    modifier: Modifier = Modifier,
    searchTestTag: String? = null
) {
    val palette = LocalKruzenPalette.current
    val tokens = LocalKruzenUiTokens.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (tokens.isCompact) 5.dp else 7.dp)
    ) {
        OutlinedTextField(
            value = searchQuery,
            onValueChange = onSearchQueryChange,
            placeholder = { Text(searchPlaceholder, fontSize = 12.sp) },
            leadingIcon = {
                Icon(Icons.Default.Search, contentDescription = null, tint = palette.rose, modifier = Modifier.size(18.dp))
            },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChange("") }, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Default.Close, contentDescription = "Hapus pencarian", tint = palette.textMuted, modifier = Modifier.size(15.dp))
                    }
                }
            },
            singleLine = true,
            shape = RoundedCornerShape(tokens.smallCornerRadius),
            modifier = Modifier
                .fillMaxWidth()
                .let { m -> if (searchTestTag != null) m.testTag(searchTestTag) else m }
        )

        if (filterOptions.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                filterOptions.forEach { (key, label) ->
                    val isSelected = selectedFilterKey == key
                    FilterChip(
                        selected = isSelected,
                        onClick = { onSelectFilterKey(key) },
                        label = {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                softWrap = false
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = palette.dark,
                            selectedLabelColor = palette.cream
                        ),
                        shape = RoundedCornerShape(tokens.smallCornerRadius)
                    )
                }
            }
        }
    }
}
