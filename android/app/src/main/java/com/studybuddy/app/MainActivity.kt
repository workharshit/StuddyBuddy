package com.studybuddy.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FilterList
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import com.studybuddy.app.ui.theme.AppleColors
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.studybuddy.app.service.StudyBuddyForegroundService
import com.studybuddy.app.ui.StudyBuddyViewModel
import com.studybuddy.app.ui.screens.FiltersScreen
import com.studybuddy.app.ui.screens.ForwardedLogScreen
import com.studybuddy.app.ui.screens.PairingScreen
import com.studybuddy.app.ui.screens.StatusScreen
import com.studybuddy.app.ui.screens.StudyModeScreen
import com.studybuddy.app.ui.screens.TroubleshootingScreen
import com.studybuddy.app.ui.theme.StudyBuddyTheme

private data class NavTab(val route: String, val label: String, val icon: ImageVector)

class MainActivity : ComponentActivity() {
    private val vm: StudyBuddyViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        StudyBuddyForegroundService.start(this)

        setContent {
            StudyBuddyTheme {
                StudyBuddyMainScaffold(vm)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshPermissions()
    }
}

@Composable
private fun StudyBuddyMainScaffold(vm: StudyBuddyViewModel) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: "status"

    val tabs = listOf(
        NavTab("status", "Status", Icons.Default.Home),
        NavTab("pair", "Pair", Icons.Default.QrCodeScanner),
        NavTab("filters", "Filters", Icons.Default.FilterList),
        NavTab("study", "Study", Icons.Default.Lock),
        NavTab("logs", "Logs", Icons.Default.History)
    )

    Scaffold(
        containerColor = AppleColors.Black,
        bottomBar = {
            NavigationBar(
                containerColor = AppleColors.Card.copy(alpha = 0.96f)
            ) {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentRoute == tab.route,
                        onClick = {
                            navController.navigate(tab.route) {
                                popUpTo("status") { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = AppleColors.Blue,
                            selectedTextColor = AppleColors.Blue,
                            indicatorColor = AppleColors.Blue.copy(alpha = 0.16f),
                            unselectedIconColor = AppleColors.SecondaryLabel,
                            unselectedTextColor = AppleColors.SecondaryLabel
                        )
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = "status",
            modifier = Modifier.padding(innerPadding)
        ) {
            composable("status") {
                StatusScreen(
                    vm = vm,
                    onNavigateToPair = { navController.navigate("pair") },
                    onNavigateToHelp = { navController.navigate("help") }
                )
            }
            composable("pair") { PairingScreen(vm) }
            composable("filters") { FiltersScreen(vm) }
            composable("study") { StudyModeScreen(vm) }
            composable("logs") { ForwardedLogScreen(vm) }
            composable("help") { TroubleshootingScreen() }
        }
    }
}
