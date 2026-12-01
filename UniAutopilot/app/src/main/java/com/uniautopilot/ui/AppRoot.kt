package com.uniautopilot.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.uniautopilot.ShareBus
import com.uniautopilot.data.UniRepository
import com.uniautopilot.ui.add.AddScreen
import com.uniautopilot.ui.focus.FocusScreen
import com.uniautopilot.ui.home.HomeScreen
import com.uniautopilot.ui.theme.*
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AppViewModel @Inject constructor(repo: UniRepository) : ViewModel() {
    init { viewModelScope.launch { repo.seedIfEmpty() } }
}

@Composable
fun AppRoot(shareBus: ShareBus) {
    hiltViewModel<AppViewModel>()
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route ?: "home"
    val reduced = rememberReducedMotion()
    val d = if (reduced) 0 else 240
    val ctx = LocalContext.current
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    fun go(r: String) {
        nav.navigate(r) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
    }
    LaunchedEffect(Unit) { shareBus.content.collect { if (it != null) go("add") } }

    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Navy, Charcoal)))) {
        Scaffold(containerColor = Color.Transparent, bottomBar = { BottomBar(route, ::go) }) { pad ->
            NavHost(
                nav, startDestination = "home", modifier = Modifier.padding(pad),
                enterTransition = { fadeIn(tween(d)) + slideInVertically(tween(d)) { if (reduced) 0 else it / 24 } },
                exitTransition = { fadeOut(tween(d / 2)) },
                popEnterTransition = { fadeIn(tween(d)) },
                popExitTransition = { fadeOut(tween(d / 2)) },
            ) {
                composable("home") { HomeScreen(onStartFocus = { go("focus") }) }
                composable("add") { AddScreen(onStartFocus = { go("focus") }, shareBus = shareBus) }
                composable("focus") { FocusScreen(onHome = { go("home") }) }
            }
        }
    }
}

@Composable
private fun BottomBar(route: String, go: (String) -> Unit) {
    NavigationBar(containerColor = Charcoal) {
        listOf(Triple("home", "Home", Icons.Rounded.Home), Triple("add", "Add", Icons.Rounded.AddCircle), Triple("focus", "Focus", Icons.Rounded.Timer))
            .forEach { (r, label, icon) ->
                val sel = route == r
                val sc by animateFloatAsState(if (sel) 1.18f else 1f, tween(200), label = "navscale")
                NavigationBarItem(
                    selected = sel, onClick = { go(r) }, label = { Text(label) },
                    icon = { Icon(icon, label, Modifier.graphicsLayer { scaleX = sc; scaleY = sc }) },
                    colors = NavigationBarItemDefaults.colors(indicatorColor = DeepEmerald, selectedIconColor = Gold, selectedTextColor = Gold,
                        unselectedIconColor = TextLo, unselectedTextColor = TextLo),
                )
            }
    }
}
