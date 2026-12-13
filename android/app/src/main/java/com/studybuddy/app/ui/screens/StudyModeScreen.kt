package com.studybuddy.app.ui.screens

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.theme.AppleCard
import com.studybuddy.app.ui.theme.AppleColors
import com.studybuddy.app.ui.theme.AppleSectionHeader
import java.util.Calendar

@Composable
fun StudyModeScreen(vm: StudyBuddyViewModel) {
    val ctx = LocalContext.current
    val study by vm.studyState.collectAsState()
    val perms by vm.permissions.collectAsState()
    var selectedProfileId by remember(study.profileId) { mutableStateOf(study.profileId) }
    val selectedProfile = study.profiles.find { it.id == selectedProfileId } ?: study.profiles.first()
    var durationSlider by remember(selectedProfile.id) {
        mutableFloatStateOf(selectedProfile.durationMinutes.toFloat())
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
            title = "Focus Mode",
            subtitle = "Auto-DND, app blocking & schedules"
        )

        AppleCard {
            Text("Profiles", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                study.profiles.forEach { profile ->
                    FilterChip(
                        selected = profile.id == selectedProfile.id,
                        onClick = { selectedProfileId = profile.id },
                        label = { Text(profile.name) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Session Duration: ${durationSlider.toInt()} min",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium
            )
            Slider(
                value = durationSlider,
                onValueChange = { durationSlider = it },
                valueRange = 15f..180f,
                steps = 10
            )
            if (study.active) {
                Button(
                    onClick = { vm.stopStudySession() },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = AppleColors.Red),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("End Focus Session")
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { vm.startStudySession(selectedProfile.id, durationSlider.toInt()) },
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Start ${selectedProfile.name}")
                    }
                    OutlinedButton(
                        onClick = { vm.saveProfile(selectedProfile.copy(durationMinutes = durationSlider.toInt())) },
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("Save")
                    }
                }
            }
        }

        AppleCard {
            Text("Rules & Safeguards", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(8.dp))
            SettingToggleRow(
                title = "Auto-DND during Focus",
                subtitle = "Silences phone & restores previous filter afterward",
                checked = study.autoDnd,
                onCheckedChange = { vm.updateStudySettings(autoDnd = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Auto-dismiss blocked alerts",
                subtitle = "Silently clears notifications from blocklisted apps",
                checked = study.autoDismissBlocked,
                onCheckedChange = { vm.updateStudySettings(autoDismissBlocked = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Full-screen App Blocker",
                subtitle = "Shows Focus reminder over distracting apps",
                checked = study.blockAppOverlay,
                onCheckedChange = { vm.updateStudySettings(blockAppOverlay = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Repeat-caller bypass (2x in 3m)",
                subtitle = "Forwards repeat callers as urgent even if not whitelisted",
                checked = study.repeatCallerBypassEnabled,
                onCheckedChange = { vm.updateStudySettings(repeatCallerBypassEnabled = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Grayscale Reminder",
                subtitle = "Shows reminder when a session begins",
                checked = study.grayscaleReminder,
                onCheckedChange = { vm.updateStudySettings(grayscaleReminder = it) }
            )
        }

        AppleCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Short-Video Blocker", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = if (perms.accessibilityEnabled) "Active" else "Needs Accessibility",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (perms.accessibilityEnabled) AppleColors.Green else AppleColors.Red
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Exits & blocks Reels, Shorts & Spotlight the instant you tap or open them (Android keeps the tab icon visible inside Instagram/YouTube).",
                style = MaterialTheme.typography.bodySmall
            )
            if (!perms.accessibilityEnabled) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Enable StudyBuddy Accessibility Service")
                }
            }
            Spacer(Modifier.height(8.dp))
            SettingToggleRow(
                title = "Block Instagram Reels",
                subtitle = "Exits Reels tab & clips player (keeps Instagram DMs)",
                checked = study.blockInstagramReels,
                onCheckedChange = { vm.updateStudySettings(blockInstagramReels = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Block YouTube Shorts",
                subtitle = "Exits Shorts player & tab (keeps lectures & search)",
                checked = study.blockYoutubeShorts,
                onCheckedChange = { vm.updateStudySettings(blockYoutubeShorts = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Block Snapchat Spotlight",
                subtitle = "Exits Spotlight feed (keeps snaps & chats)",
                checked = study.blockSnapchatSpotlight,
                onCheckedChange = { vm.updateStudySettings(blockSnapchatSpotlight = it) }
            )
            HorizontalDivider(color = AppleColors.Hairline.copy(alpha = 0.45f))
            SettingToggleRow(
                title = "Block 24/7 (Always On)",
                subtitle = "Off = block only during active Study Mode sessions",
                checked = study.shortFormAlwaysOn,
                onCheckedChange = { vm.updateStudySettings(shortFormAlwaysOn = it) }
            )
        }

        AppleCard {
            Text("Recurring Schedule", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(6.dp))
            val sched = study.schedule
            SettingToggleRow(
                title = sched.label,
                subtitle = String.format(
                    "%02d:%02d – %02d:%02d (%s)",
                    sched.startHour,
                    sched.startMinute,
                    sched.endHour,
                    sched.endMinute,
                    sched.profileId
                ),
                checked = sched.enabled,
                onCheckedChange = { vm.saveSchedule(sched.copy(enabled = it)) }
            )
            val dayItems = listOf(
                Calendar.MONDAY to "M",
                Calendar.TUESDAY to "T",
                Calendar.WEDNESDAY to "W",
                Calendar.THURSDAY to "T",
                Calendar.FRIDAY to "F",
                Calendar.SATURDAY to "S",
                Calendar.SUNDAY to "S"
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                dayItems.forEach { (dayConst, label) ->
                    val active = dayConst in sched.daysOfWeek
                    FilterChip(
                        selected = active,
                        onClick = {
                            val nextDays = if (active) sched.daysOfWeek - dayConst else sched.daysOfWeek + dayConst
                            vm.saveSchedule(sched.copy(daysOfWeek = nextDays))
                        },
                        label = { Text(label) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
