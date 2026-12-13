package com.studybuddy.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleCard
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleIconBadge

@Composable
fun ContactsPickerScreen(vm: StudyBuddyViewModel) {
    val allowedContacts by vm.allowedContacts.collectAsState()
    val deviceContacts by vm.deviceContacts.collectAsState()
    val perms by vm.permissions.collectAsState()

    var search by remember { mutableStateOf("") }
    var customGroupOrName by remember { mutableStateOf("") }
    var customPhone by remember { mutableStateOf("") }

    LaunchedEffect(perms.contactsGranted) {
        if (perms.contactsGranted) vm.loadDeviceContacts()
    }

    val allowedKeys = remember(allowedContacts) { allowedContacts.map { it.normalizedKey }.toSet() }
    val filteredDevice = remember(deviceContacts, search) {
        if (search.isBlank()) deviceContacts
        else deviceContacts.filter {
            it.displayName.contains(search, ignoreCase = true) ||
                it.phoneNumber.contains(search, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .padding(horizontal = 18.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            AppleCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AppleIconBadge(Icons.Default.PersonAdd, AppleColors.Blue)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text("Add Contact or WhatsApp Group", style = MaterialTheme.typography.titleMedium)
                        Text("Star contacts for urgent VIP alerts", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = customGroupOrName,
                    onValueChange = { customGroupOrName = it },
                    label = { Text("Exact Contact or Group Name") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customPhone,
                        onValueChange = { customPhone = it },
                        label = { Text("Phone (optional)") },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = {
                            vm.addManualContactOrGroup(customGroupOrName, customPhone, isVip = true)
                            customGroupOrName = ""
                            customPhone = ""
                        },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    ) {
                        Text("Add VIP")
                    }
                }
            }
        }

        item {
            Text(
                "Whitelisted (${allowedContacts.size})",
                style = MaterialTheme.typography.titleMedium
            )
        }

        items(allowedContacts, key = { "allowed_${it.normalizedKey}" }) { c ->
            AppleCard(containerColor = AppleColors.CardElevated) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(c.displayName, fontWeight = FontWeight.SemiBold)
                        if (c.phoneNumber.isNotBlank()) {
                            Text(c.phoneNumber, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    IconButton(onClick = { vm.toggleContactVip(c) }) {
                        Icon(
                            imageVector = if (c.isVip) Icons.Filled.Star else Icons.Outlined.StarBorder,
                            contentDescription = "VIP",
                            tint = if (c.isVip) AppleColors.Orange else AppleColors.SecondaryLabel
                        )
                    }
                    IconButton(onClick = { vm.removeContact(c.normalizedKey) }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove", tint = AppleColors.Red)
                    }
                }
            }
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Device Contacts", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(onClick = { vm.loadDeviceContacts() }, shape = RoundedCornerShape(999.dp)) {
                    Text("Reload")
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search contacts") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )
            if (!perms.contactsGranted) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Grant Contacts permission on the Status tab to browse your phonebook.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppleColors.Red
                )
            }
        }

        items(filteredDevice, key = { "dev_${it.normalizedKey}" }) { item ->
            val checked = item.normalizedKey in allowedKeys
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = checked,
                    onCheckedChange = { vm.toggleContactAllowed(item, checked) }
                )
                Column(Modifier.weight(1f)) {
                    Text(item.displayName)
                    Text(item.phoneNumber, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
