package app.callerface

import android.app.role.RoleManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navDeepLink
import app.callerface.ui.SetupBanner
import app.callerface.ui.block.BlocklistScreen
import app.callerface.ui.contacts.ContactsScreen
import app.callerface.ui.lookup.LookupScreen
import app.callerface.ui.settings.SettingsScreen
import app.callerface.ui.theme.CallerFaceTheme
import dagger.hilt.android.AndroidEntryPoint

/** The four top level destinations. */
private enum class TopLevel(
    val route: String,
    val icon: ImageVector,
    val labelRes: Int,
) {
    SEARCH("search", Icons.Default.Search, R.string.nav_search),
    CONTACTS("contacts", Icons.Default.Contacts, R.string.nav_contacts),
    BLOCKLIST("blocklist", Icons.Default.Block, R.string.nav_blocklist),
    SETTINGS("settings", Icons.Default.Settings, R.string.nav_settings),
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val deepLinkNumber = intent?.data?.lastPathSegment

        setContent {
            CallerFaceTheme {
                CallerFaceApp(deepLinkNumber)
            }
        }
    }
}

@Composable
private fun CallerFaceApp(deepLinkNumber: String?) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val context = LocalContext.current

    var initialNumber by rememberSaveable { mutableStateOf(deepLinkNumber) }
    var showSetup by rememberSaveable { mutableStateOf(false) }

    // The screening role is what makes the app work at all. Check it on every
    // resume. The setup screen guides the user but never blocks the search,
    // because looking a number up does not need the role.
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                showSetup = !hasCallScreeningRole(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                TopLevel.entries.forEach { destination ->
                    val selected = currentDestination?.hierarchy?.any { it.route == destination.route } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(destination.icon, contentDescription = stringResource(destination.labelRes))
                        },
                        label = { Text(stringResource(destination.labelRes)) },
                    )
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = TopLevel.SEARCH.route,
            modifier = Modifier.padding(innerPadding),
        ) {
            composable(TopLevel.SEARCH.route) {
                Column(Modifier.fillMaxSize()) {
                    if (showSetup) {
                        SetupBanner(onDismiss = { showSetup = false })
                    }
                    LookupScreen(initialNumber = initialNumber)
                    initialNumber = null
                }
            }
            composable(TopLevel.CONTACTS.route) {
                ContactsScreen(onLookup = { number ->
                    navController.navigate(TopLevel.SEARCH.route) {
                        launchSingleTop = true
                    }
                })
            }
            composable(TopLevel.BLOCKLIST.route) {
                BlocklistScreen()
            }
            composable(TopLevel.SETTINGS.route) {
                SettingsScreen()
            }
        }
    }
}

/**
 * True when this app holds the call screening role.
 *
 * Without that role the platform never hands incoming calls to the app, so the
 * whole feature is silently dead. This is the one check that matters.
 */
fun hasCallScreeningRole(context: Context): Boolean = runCatching {
    val roleManager = context.getSystemService(RoleManager::class.java)
    roleManager?.isRoleAvailable(RoleManager.ROLE_CALL_SCREENING) == true &&
        roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING)
}.getOrDefault(false)
