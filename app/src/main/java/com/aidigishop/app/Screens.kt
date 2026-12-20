package com.aidigishop.app

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

// Sab Screens ke naam yahan hain
sealed class Screen(val route: String, val title: String) {
    object Dashboard : Screen("dashboard", "Dashboard")
    object Sale : Screen("sale", "Sale")
    object Products : Screen("products", "Products")
    object Customers : Screen("customers", "Customers")
    object Reports : Screen("reports", "Reports")
    object Security : Screen("security", "Security")
    object Settings : Screen("settings", "Settings")
}

@Composable
fun ScreensNav() {
    var currentScreen by remember { mutableStateOf<Screen>(Screen.Dashboard) }

    Column(modifier = Modifier.padding(16.dp)) {
        Text("AiDigiShop", style = MaterialTheme.typography.headlineMedium)
        Spacer(modifier = Modifier.height(16.dp))

        // Buttons - Screen Kit
        Button(onClick = { currentScreen = Screen.Dashboard }, modifier = Modifier.fillMaxWidth()) { Text("Dashboard") }
        Button(onClick = { currentScreen = Screen.Sale }, modifier = Modifier.fillMaxWidth()) { Text("Sale") }
        Button(onClick = { currentScreen = Screen.Products }, modifier = Modifier.fillMaxWidth()) { Text("Products") }
        Button(onClick = { currentScreen = Screen.Customers }, modifier = Modifier.fillMaxWidth()) { Text("Customers") }
        Button(onClick = { currentScreen = Screen.Reports }, modifier = Modifier.fillMaxWidth()) { Text("Reports") }
        Button(onClick = { currentScreen = Screen.Security }, modifier = Modifier.fillMaxWidth()) { Text("Security") }
        Button(onClick = { currentScreen = Screen.Settings }, modifier = Modifier.fillMaxWidth()) { Text("Settings") }

        Spacer(modifier = Modifier.height(20.dp))
        Text("Abhi khuli hui Screen: ${currentScreen.title}")
    }
}
