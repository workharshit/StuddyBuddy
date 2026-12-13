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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleCard
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleSectionHeader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ForwardedLogScreen(vm: StudyBuddyViewModel) {
    val logs by vm.forwardedLogs.collectAsState()
    val fmt = SimpleDateFormat("MMM d, HH:mm:ss", Locale.getDefault())

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppleSectionHeader(title = "Activity Log", subtitle = "Stored locally on device")
            OutlinedButton(onClick = { vm.clearLogs() }, shape = RoundedCornerShape(999.dp)) {
                Text("Clear")
            }
        }
        if (logs.isEmpty()) {
            AppleCard {
                Text("No forwarded or blocked events recorded yet.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(logs, key = { it.id }) { item ->
                    val badgeColor = when {
                        item.urgent -> AppleColors.Red
                        item.status == "BLOCKED" -> AppleColors.Orange
                        else -> AppleColors.Green
                    }
                    AppleCard(borderColor = if (item.urgent) AppleColors.Red.copy(alpha = 0.5f) else AppleColors.Hairline.copy(alpha = 0.55f)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${item.appName} • ${item.sender.ifBlank { item.title }}",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = badgeColor.copy(alpha = 0.18f)
                            ) {
                                Text(
                                    text = if (item.urgent) "URGENT" else item.status,
                                    color = badgeColor,
                                    style = MaterialTheme.typography.labelMedium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                )
                            }
                        }
                        if (item.text.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(item.text, style = MaterialTheme.typography.bodyMedium)
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "${fmt.format(Date(item.timestamp))}${item.urgentReason?.let { " • $it" } ?: ""}",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    }
}
