package com.studybuddy.app.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueryStats
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studybuddy.app.protocol.ConnectionStatus
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleCard
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleSectionHeader
import com.studybuddy.app.ui.theme.AppleSettingsRow

@Composable
fun StatusScreen(
    vm: StudyBuddyViewModel,
    onNavigateToPair: () -> Unit,
    onNavigateToHelp: () -> Unit
) {
    val ctx = LocalContext.current
    val status by vm.connectionStatus.collectAsState()
    val pcName by vm.pairedPcName.collectAsState()
    val lastError by vm.lastConnectionError.collectAsState()
    val study by vm.studyState.collectAsState()
    val perms by vm.permissions.collectAsState()
    var testResult by remember { mutableStateOf<String?>(null) }

    val runtimePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.refreshPermissions()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AppleSectionHeader(
            title = "StudyBuddy",
            subtitle = "100% offline peer-to-peer bridge • AES-256-GCM"
        )

        // Connection Status Hero Pill Card
        val dotColor = when (status) {
            ConnectionStatus.CONNECTED -> AppleColors.Green
            ConnectionStatus.SEARCHING -> AppleColors.Orange
            ConnectionStatus.DISCONNECTED -> AppleColors.Red
        }
        AppleCard(
            borderColor = dotColor.copy(alpha = 0.35f)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(11.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (status) {
                            ConnectionStatus.CONNECTED -> "Connected to ${pcName ?: "PC"}"
                            ConnectionStatus.SEARCHING -> "Searching for ${pcName ?: "PC"}…"
                            ConnectionStatus.DISCONNECTED -> "Not Paired"
                        },
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Direct LAN WebSocket • Zero cloud servers",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val sent = vm.sendTestNotification()
                        testResult = if (sent) "Encrypted test alert delivered to PC."
                        else "Connect to your PC first."
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Filled.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Test Alert")
                }
                OutlinedButton(
                    onClick = { if (pcName == null) onNavigateToPair() else vm.reconnectNow() },
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(if (pcName == null) "Pair PC" else "Reconnect")
                }
            }
            testResult?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, color = AppleColors.Blue)
            }
            if (status != ConnectionStatus.CONNECTED && lastError != null) {
                Spacer(Modifier.height(6.dp))
                Text(lastError!!, style = MaterialTheme.typography.bodySmall, color = AppleColors.Orange)
            }
        }

        // Apple-style Focus Ring Card
        AppleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val progress = if (study.active && study.startedAt != null && study.endsAt != null) {
                    val total = (study.endsAt!! - study.startedAt!!).coerceAtLeast(1L).toFloat()
                    val left = (study.endsAt!! - System.currentTimeMillis()).coerceAtLeast(0L).toFloat()
                    (left / total).coerceIn(0f, 1f)
                } else {
                    0f
                }

                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
                    Canvas(modifier = Modifier.size(72.dp)) {
                        drawArc(
                            color = AppleColors.CardElevated,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                        )
                        drawArc(
                            color = if (study.active) AppleColors.Green else AppleColors.Blue,
                            startAngle = -90f,
                            sweepAngle = 360f * (if (study.active) progress else 0.12f),
                            useCenter = false,
                            style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Icon(
                        imageVector = Icons.Default.Lock,
                        contentDescription = null,
                        tint = if (study.active) AppleColors.Green else AppleColors.Blue,
                        modifier = Modifier.size(24.dp)
                    )
                }

                Spacer(Modifier.width(16.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (study.active) study.profileName else "Focus Idle",
                        style = MaterialTheme.typography.titleMedium
                    )
                    if (study.active && study.endsAt != null) {
                        val minsLeft = ((study.endsAt!! - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L) + 1
                        Text(
                            text = "$minsLeft min left • ${study.blockedCount} blocked",
                            style = MaterialTheme.typography.bodyMedium,
                            color = AppleColors.Green
                        )
                    } else {
                        Text(
                            text = "Silence distractions & block distracting apps.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }

            if (study.active && study.grayscaleReminder) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = AppleColors.CardElevated
                ) {
                    Text(
                        text = "Tip: Enable Grayscale / Bedtime Mode in Quick Settings for extra calm.",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            Spacer(Modifier.height(14.dp))
            if (study.active) {
                Button(
                    onClick = { vm.stopStudySession() },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleColors.Red),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("End Focus Session")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { vm.startStudySession("normal") },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Focus 50m")
                    }
                    OutlinedButton(
                        onClick = { vm.startStudySession("exam") },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Exam 90m")
                    }
                }
            }
        }

        // Apple Grouped Permissions Card
        AppleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Device Permissions", style = MaterialTheme.typography.titleMedium)
                OutlinedButton(
                    onClick = { vm.refreshPermissions() },
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text("Refresh", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "On Android 13+, if Notification or Accessibility shows 'Restricted setting', open App Info → ⋮ → Allow restricted settings.",
                style = MaterialTheme.typography.bodySmall
            )
            Spacer(Modifier.height(10.dp))

            PermItem(
                icon = Icons.Default.NotificationsActive,
                color = AppleColors.Blue,
                title = "Notification Access",
                subtitle = "Forward whitelisted alerts while on DND",
                granted = perms.notificationListenerEnabled
            ) { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }

            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))

            PermItem(
                icon = Icons.Default.DoNotDisturbOn,
                color = AppleColors.Indigo,
                title = "Do Not Disturb Access",
                subtitle = "Auto-DND during Focus sessions",
                granted = perms.dndPolicyGranted
            ) { ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }

            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))

            PermItem(
                icon = Icons.Default.QueryStats,
                color = AppleColors.Orange,
                title = "Usage Access",
                subtitle = "Detect distracting foreground apps",
                granted = perms.usageStatsGranted
            ) { ctx.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }

            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))

            PermItem(
                icon = Icons.Default.AccessibilityNew,
                color = AppleColors.Green,
                title = "App Blocker Accessibility",
                subtitle = "Instant focus overlay over blocked apps",
                granted = perms.accessibilityEnabled
            ) { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }

            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))

            PermItem(
                icon = Icons.Default.BatteryChargingFull,
                color = AppleColors.Green,
                title = "Unrestricted Battery",
                subtitle = "Keep P2P bridge alive in background",
                granted = perms.batteryOptimizationIgnored
            ) { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) }

            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))

            PermItem(
                icon = Icons.Default.Contacts,
                color = AppleColors.Blue,
                title = "Contacts, Phone & Call Log",
                subtitle = "Family matching & repeat-caller bypass",
                granted = perms.contactsGranted && perms.phoneAndCallLogGranted
            ) {
                val toRequest = buildList {
                    add(Manifest.permission.READ_CONTACTS)
                    add(Manifest.permission.READ_PHONE_STATE)
                    add(Manifest.permission.READ_CALL_LOG)
                    add(Manifest.permission.CAMERA)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        add(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }.toTypedArray()
                runtimePermLauncher.launch(toRequest)
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onNavigateToHelp,
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Text("LAN & Firewall Troubleshooting Guide")
            }
        }
    }
}

@Composable
private fun PermItem(
    icon: ImageVector,
    color: Color,
    title: String,
    subtitle: String,
    granted: Boolean,
    onGrant: () -> Unit
) {
    AppleSettingsRow(icon = icon, iconBg = color, title = title, subtitle = subtitle) {
        if (granted) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Enabled",
                tint = AppleColors.Green,
                modifier = Modifier.size(22.dp)
            )
        } else {
            OutlinedButton(onClick = onGrant, shape = RoundedCornerShape(999.dp)) {
                Text("Allow", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
fun TroubleshootingScreen() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppleColors.Black)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AppleSectionHeader(
            title = "LAN Help",
            subtitle = "Direct local network troubleshooting"
        )

        GuideCard(
            title = "1. Windows Firewall Rule",
            body = "If your Windows Wi-Fi is set to Public, Defender Firewall blocks port 8787. Set Wi-Fi to Private or run in Administrator PowerShell on PC:",
            code = "New-NetFirewallRule -DisplayName \"StudyBuddy WebSocket\" -Direction Inbound -Protocol TCP -LocalPort 8787 -Action Allow -Profile Any"
        )

        GuideCard(
            title = "2. Router Client Isolation",
            body = "Campus, hotel, and Guest Wi-Fi networks often enable Client/AP Isolation, blocking device-to-device traffic. Connect to your private SSID or use Phone Hotspot."
        )

        GuideCard(
            title = "3. Phone Hotspot Fallback",
            body = "1. Turn on Mobile Hotspot on Android (Mobile Data can stay OFF).\n2. Connect your PC to the hotspot.\n3. Select the hotspot IP in StudyBuddy PC → Pair.\n4. Scan the QR code or tap Reconnect."
        )
    }
}

@Composable
private fun GuideCard(title: String, body: String, code: String? = null) {
    AppleCard {
        Text(title, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(6.dp))
        Text(body, style = MaterialTheme.typography.bodySmall)
        if (code != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = code,
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.bodySmall,
                color = AppleColors.Blue
            )
        }
    }
}
