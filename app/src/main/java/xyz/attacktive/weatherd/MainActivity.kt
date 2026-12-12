package xyz.attacktive.weatherd

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.tappableElement
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import xyz.attacktive.weatherd.diagnostics.Diagnostics
import xyz.attacktive.weatherd.ui.home.CoffeeBillingViewModel
import xyz.attacktive.weatherd.ui.home.HomeScreen
import xyz.attacktive.weatherd.ui.settings.SettingsScreen
import xyz.attacktive.weatherd.ui.theme.WeatherdTheme

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
	private val coffeeBilling: CoffeeBillingViewModel by viewModels()

	private val requestLocationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
		// The wallpaper reads the granted permission on its next refresh, so there's nothing to do here.
	}

	override fun onCreate(savedInstanceState: Bundle?) {
		super.onCreate(savedInstanceState)
		recordActivity("activity_created", intent, savedInstanceState != null)

		requestLocationPermissionIfNeeded()

		setContent {
			WeatherdTheme {
				val navController = rememberNavController()

				// Keep light icons over Home's scene, but match opaque three-button bars to the native theme.
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
					val backStackEntry by navController.currentBackStackEntryAsState()
					val darkTheme = isSystemInDarkTheme()
					val settingsVisible = backStackEntry?.destination?.route == "settings"
					val density = LocalDensity.current
					val layoutDirection = LocalLayoutDirection.current
					val tappable = WindowInsets.tappableElement
					val opaqueNavigation = tappable.getLeft(density, layoutDirection) > 0 || tappable.getRight(density, layoutDirection) > 0 || tappable.getBottom(density) > 0
					val lightStatusBar = !darkTheme && settingsVisible
					val lightNavigationBar = !darkTheme && (settingsVisible || opaqueNavigation)
					SideEffect {
						val controller = WindowCompat.getInsetsController(window, window.decorView)
						controller.isAppearanceLightStatusBars = lightStatusBar
						controller.isAppearanceLightNavigationBars = lightNavigationBar
					}
				}

				NavHost(navController = navController, startDestination = "home") {
					composable("home") {
						val coffeeCheckoutState by coffeeBilling.checkout.state.collectAsStateWithLifecycle()

						HomeScreen(
							onNavigateToSettings = { navController.navigate("settings") },
							coffeeCheckoutState = coffeeCheckoutState,
							onBuyCoffee = ::buyCoffee
						)
					}

					composable("settings") {
						SettingsScreen(onNavigateBack = { navController.popBackStack("home", inclusive = false) })
					}
				}
			}
		}
	}

	override fun onNewIntent(intent: Intent) {
		super.onNewIntent(intent)
		recordActivity("activity_new_intent", intent)
	}

	override fun onStart() {
		super.onStart()
		recordActivity("activity_started", intent)
	}

	override fun onResume() {
		super.onResume()
		recordActivity("activity_resumed", intent)
		coffeeBilling.checkout.refresh()
	}

	private fun buyCoffee() = coffeeBilling.launch(this) {
		Toast.makeText(this, R.string.coffee_checkout_unavailable, Toast.LENGTH_SHORT).show()
	}

	private fun recordActivity(event: String, launchIntent: Intent?, restored: Boolean? = null) {
		val action = when (launchIntent?.action) {
			Intent.ACTION_MAIN -> "main"
			null -> "none"
			else -> "other"
		}

		// Do not dump external intent data, extras, referrers, or arbitrary action/category strings.
		val fields = mutableListOf(
			"task_id" to taskId.toString(),
			"action" to action,
			"launcher_category" to (launchIntent?.hasCategory(Intent.CATEGORY_LAUNCHER) == true).toString(),
			"flags" to (launchIntent?.flags ?: 0).toString(16),
			"restored" to (restored?.toString() ?: "not_applicable")
		)

		when (event) {
			"activity_created" -> {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
					val caller = runCatching { launchedFromPackage to launchedFromUid }.getOrNull()
					fields += callerFields("initial", true, caller)
				} else {
					fields += callerFields("initial", false, null)
				}
			}

			"activity_new_intent" -> {
				if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
					val caller = runCatching { currentCaller.let { it.getPackage() to it.uid } }.getOrNull()
					fields += callerFields("new_intent", true, caller)
				} else {
					fields += callerFields("new_intent", false, null)
				}
			}
		}

		Diagnostics.get(this).record(event, *fields.toTypedArray())
	}

	private fun callerFields(source: String, supported: Boolean, caller: Pair<String?, Int>?): List<Pair<String, String>> {
		val fallback = if (supported) {
			"unavailable"
		} else {
			"unsupported"
		}

		return listOf(
			"caller_source" to source,
			"caller_package" to (caller?.first ?: fallback),
			"caller_uid" to (caller?.second?.takeIf { it != Process.INVALID_UID }?.toString() ?: fallback)
		)
	}

	private fun requestLocationPermissionIfNeeded() {
		val permission = Manifest.permission.ACCESS_COARSE_LOCATION
		val granted = ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
		if (!granted) {
			requestLocationPermission.launch(permission)
		}
	}
}
