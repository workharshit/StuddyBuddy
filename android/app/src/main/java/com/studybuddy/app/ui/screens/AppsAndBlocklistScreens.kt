package com.studybuddy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studybuddy.app.ui.InstalledAppItem
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleSectionHeader

@Composable
fun FiltersScreen(vm: StudyBuddyViewModel) {
    var selectedTab by remember { mutableIntStateOf(0) }
    val titles = listOf("People", "Allowed", "Blocked")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            AppleSectionHeader(
                title = "Filters",
                subtitle = "Whitelist family & silence everything else"
            )
            TabRow(
                selectedTabIndex = selectedTab,
                containerColor = AppleColors.Card,
                contentColor = AppleColors.Label,
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                titles.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTab == index,
                        onClick = { selectedTab = index },
                        text = { Text(title) }
                    )
                }
            }
        }
        when (selectedTab) {
            0 -> ContactsPickerScreen(vm)
            1 -> AppsPickerScreen(vm)
            2 -> BlocklistScreen(vm)
        }
    }
}

@Composable
fun AppsPickerScreen(vm: StudyBuddyViewModel) {
    val allowedApps by vm.allowedApps.collectAsState()
    val installed by vm.installedApps.collectAsState()
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.loadInstalledApps() }

    val allowedPkgs = remember(allowedApps) { allowedApps.map { it.packageName }.toSet() }
    val combined = remember(allowedApps, installed, query) {
        val map = LinkedHashMap<String, InstalledAppItem>()
        allowedApps.forEach { map[it.packageName] = InstalledAppItem(it.packageName, it.appName) }
        installed.forEach { if (!map.containsKey(it.packageName)) map[it.packageName] = it }
        val all = map.values.toList()
        if (query.isBlank()) all
        else all.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Only notifications from checked apps matching whitelisted contacts are forwarded to PC.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search apps") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(combined, key = { it.packageName }) { item ->
                val checked = item.packageName in allowedPkgs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { vm.toggleAllowedApp(item, checked) }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(item.appName, fontWeight = FontWeight.Medium)
                        Text(item.packageName, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
fun BlocklistScreen(vm: StudyBuddyViewModel) {
    val blockedApps by vm.blockedApps.collectAsState()
    val installed by vm.installedApps.collectAsState()
    var query by remember { mutableStateOf("") }

    LaunchedEffect(Unit) { vm.loadInstalledApps() }

    val blockedPkgs = remember(blockedApps) { blockedApps.map { it.packageName }.toSet() }
    val combined = remember(blockedApps, installed, query) {
        val map = LinkedHashMap<String, InstalledAppItem>()
        blockedApps.forEach { map[it.packageName] = InstalledAppItem(it.packageName, it.appName) }
        installed.forEach { if (!map.containsKey(it.packageName)) map[it.packageName] = it }
        val all = map.values.toList()
        if (query.isBlank()) all
        else all.filter {
            it.appName.contains(query, ignoreCase = true) ||
                it.packageName.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            "Checked apps have notifications auto-dismissed and trigger the Focus Blocker overlay during Study Mode.",
            style = MaterialTheme.typography.bodySmall
        )
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search apps to block") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth()
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(combined, key = { it.packageName }) { item ->
                val checked = item.packageName in blockedPkgs
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { vm.toggleBlockedApp(item, checked) }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(item.appName, fontWeight = FontWeight.Medium)
                        Text(item.packageName, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}
