package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.cloud.ManagedDeviceDoc
import com.example.data.AppCategory
import com.example.data.WorkGuardDatabase
import com.example.policy.InstalledAppsScanner

private data class AppDisplayRow(
    val packageName: String,
    val label: String,
    val category: String,
    val isInstalledOnPhone: Boolean,
)

private val CATEGORY_FILTERS = listOf(
    "All",
    "Locked",
    AppCategory.STORE,
    AppCategory.PAYMENT,
    AppCategory.MUSIC,
    AppCategory.TV,
    AppCategory.SOCIAL,
    AppCategory.VIDEO,
    AppCategory.FILES,
    AppCategory.WORK,
)

@Composable
fun InstalledAppsScreen(
    device: ManagedDeviceDoc,
    isBusy: Boolean,
    onBack: () -> Unit,
    onRefreshApps: () -> Unit,
    onSaveLockedPackages: (List<String>) -> Unit,
) {
    BackHandler(onBack = onBack)

    val cs = MaterialTheme.colorScheme
    val catalogByPkg = remember {
        WorkGuardDatabase.DEFAULT_APP_CATALOG.associateBy { it.packageName }
    }
    val initialLocked = remember(device.id, device.lockedPackages) {
        device.lockedPackages
            .filter { it != InstalledAppsScanner.PLAY_STORE_PACKAGE }
            .toSet()
    }
    var draftLocked by remember(device.id, device.lockedPackages) {
        mutableStateOf(initialLocked)
    }
    var customApps by remember(device.id) { mutableStateOf<List<AppDisplayRow>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(if (device.installedApps.isNotEmpty()) 0 else 1) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf("All") }
    var showAddDialog by remember { mutableStateOf(false) }

    val installedRows = remember(device.installedApps, customApps) {
        val decoded = InstalledAppsScanner.decodeFromCloud(device.installedApps)
            .map { entry ->
                val cat = catalogByPkg[entry.packageName]?.category ?: "Installed"
                AppDisplayRow(
                    packageName = entry.packageName,
                    label = entry.label,
                    category = cat,
                    isInstalledOnPhone = true,
                )
            }
        (customApps + decoded).distinctBy { it.packageName }.sortedBy { it.label.lowercase() }
    }

    val presetRows = remember(customApps) {
        val presets = WorkGuardDatabase.DEFAULT_APP_CATALOG
            .filter { it.packageName != InstalledAppsScanner.PLAY_STORE_PACKAGE }
            .map { rule ->
                AppDisplayRow(
                    packageName = rule.packageName,
                    label = rule.appName,
                    category = rule.category,
                    isInstalledOnPhone = false,
                )
            }
        (customApps + presets).distinctBy { it.packageName }
    }

    val sourceRows = if (selectedTab == 0) installedRows else presetRows
    val query = searchQuery.trim().lowercase()

    val filteredRows = remember(sourceRows, query, selectedFilter, draftLocked) {
        sourceRows.filter { row ->
            val matchesQuery = query.isEmpty() ||
                row.label.lowercase().contains(query) ||
                row.packageName.lowercase().contains(query)
            val matchesFilter = when (selectedFilter) {
                "All" -> true
                "Locked" -> row.packageName in draftLocked
                AppCategory.STORE -> row.category == AppCategory.STORE
                AppCategory.PAYMENT -> row.category == AppCategory.PAYMENT
                AppCategory.MUSIC -> row.category == AppCategory.MUSIC
                AppCategory.TV -> row.category == AppCategory.TV
                AppCategory.SOCIAL -> row.category == AppCategory.SOCIAL
                AppCategory.VIDEO -> row.category == AppCategory.VIDEO
                AppCategory.FILES -> row.category == AppCategory.FILES
                AppCategory.WORK -> row.category == AppCategory.WORK
                else -> true
            }
            matchesQuery && matchesFilter
        }
    }

    val hasUnsavedChanges = draftLocked != initialLocked

    Scaffold(
        contentWindowInsets = WindowInsets.safeDrawing,
        containerColor = cs.background,
        bottomBar = {
            Surface(
                color = cs.surface,
                tonalElevation = 3.dp,
                border = BorderStroke(1.dp, cs.outlineVariant),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${draftLocked.size} apps locked",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                        )
                        Text(
                            text = if (hasUnsavedChanges) "Unsaved changes — tap Apply" else "Play Store stays allowed",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (hasUnsavedChanges) cs.primary else cs.onSurfaceVariant,
                        )
                    }
                    Button(
                        onClick = {
                            onSaveLockedPackages(
                                draftLocked
                                    .filter { it != InstalledAppsScanner.PLAY_STORE_PACKAGE }
                                    .sorted()
                                    .take(200),
                            )
                        },
                        enabled = hasUnsavedChanges && !isBusy,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("installed_apps_apply_button"),
                    ) {
                        Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Apply")
                    }
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("installed_apps_back_button"),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                            contentDescription = "Back to Owner Console",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Installed Apps & Locks",
                            style = MaterialTheme.typography.titleLarge,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = device.deviceLabel.ifBlank { "Work Phone" },
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = { showAddDialog = true },
                        modifier = Modifier.testTag("add_custom_package_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Add,
                            contentDescription = "Add package name",
                        )
                    }
                    IconButton(
                        onClick = onRefreshApps,
                        enabled = !isBusy,
                        modifier = Modifier.testTag("refresh_installed_apps_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "Refresh app list from phone",
                        )
                    }
                }

                // Segmented tabs: live installed vs quick category presets
                PrimaryTabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("On Phone (${installedRows.size})") },
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Presets (${presetRows.size})") },
                    )
                }

                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search app name or package…") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("installed_apps_search_input"),
                    )

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(CATEGORY_FILTERS) { filter ->
                            val label = when (filter) {
                                AppCategory.STORE -> "Stores"
                                AppCategory.PAYMENT -> "Payment"
                                AppCategory.MUSIC -> "Music"
                                AppCategory.TV -> "TV / OTT"
                                AppCategory.SOCIAL -> "WhatsApp & Social"
                                else -> filter
                            }
                            FilterChip(
                                selected = selectedFilter == filter,
                                onClick = { selectedFilter = filter },
                                label = { Text(label) },
                                modifier = Modifier.height(48.dp),
                            )
                        }
                    }

                    if (filteredRows.isNotEmpty() && selectedFilter != "All") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    draftLocked = (draftLocked + filteredRows.map { it.packageName })
                                        .filter { it != InstalledAppsScanner.PLAY_STORE_PACKAGE }
                                        .toSet()
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Outlined.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Lock shown (${filteredRows.size})")
                            }
                            OutlinedButton(
                                onClick = {
                                    val removeSet = filteredRows.map { it.packageName }.toSet()
                                    draftLocked = draftLocked - removeSet
                                },
                                modifier = Modifier.weight(1f).height(48.dp),
                            ) {
                                Icon(Icons.Outlined.LockOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Unlock shown")
                            }
                        }
                    }
                }

                HorizontalDivider(color = cs.outlineVariant)

                if (filteredRows.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        EmptyStateCard(
                            icon = Icons.Outlined.Apps,
                            title = if (selectedTab == 0 && installedRows.isEmpty()) {
                                "App list not synced yet"
                            } else {
                                "No matching apps"
                            },
                            description = if (selectedTab == 0 && installedRows.isEmpty()) {
                                "Tap the refresh icon above once the updated WorkGuard APK is on the work phone, or switch to the Presets tab."
                            } else {
                                "Try a different search or filter chip."
                            },
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(filteredRows, key = { "${selectedTab}_${it.packageName}" }) { row ->
                            val isLocked = row.packageName in draftLocked
                            Surface(
                                onClick = {
                                    draftLocked = if (isLocked) {
                                        draftLocked - row.packageName
                                    } else {
                                        draftLocked + row.packageName
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.medium,
                                color = if (isLocked) cs.errorContainer.copy(alpha = 0.25f) else cs.surface,
                                border = BorderStroke(
                                    1.dp,
                                    if (isLocked) cs.error.copy(alpha = 0.35f) else cs.outlineVariant,
                                ),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = row.label,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${row.category} • ${row.packageName}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = cs.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    Switch(
                                        checked = isLocked,
                                        onCheckedChange = { checked ->
                                            draftLocked = if (checked) {
                                                draftLocked + row.packageName
                                            } else {
                                                draftLocked - row.packageName
                                            }
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        var pkgInput by remember { mutableStateOf("") }
        var labelInput by remember { mutableStateOf("") }
        var inputError by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add app package to lock") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pkgInput,
                        onValueChange = {
                            pkgInput = it.trim()
                            inputError = null
                        },
                        label = { Text("Package name") },
                        placeholder = { Text("com.example.store") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = labelInput,
                        onValueChange = { if (it.length <= 45) labelInput = it },
                        label = { Text("App label (optional)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (!inputError.isNullOrBlank()) {
                        Text(
                            text = inputError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when {
                            pkgInput == InstalledAppsScanner.PLAY_STORE_PACKAGE -> {
                                inputError = "Google Play Store is protected and always allowed."
                            }
                            !pkgInput.matches(Regex("^[a-zA-Z][a-zA-Z0-9_]*(\\.[a-zA-Z0-9_]+)+$")) -> {
                                inputError = "Enter a valid Android package name."
                            }
                            else -> {
                                val row = AppDisplayRow(
                                    packageName = pkgInput,
                                    label = labelInput.trim().ifBlank { pkgInput.substringAfterLast('.') },
                                    category = AppCategory.CUSTOM,
                                    isInstalledOnPhone = false,
                                )
                                customApps = (listOf(row) + customApps).distinctBy { it.packageName }
                                draftLocked = draftLocked + pkgInput
                                showAddDialog = false
                            }
                        }
                    },
                ) {
                    Text("Add & Lock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            },
        )
    }
}
