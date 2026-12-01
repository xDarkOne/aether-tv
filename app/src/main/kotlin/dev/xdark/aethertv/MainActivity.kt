package dev.xdark.aethertv

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.xdark.aethertv.ui.home.HomeScreen
import dev.xdark.aethertv.ui.home.LauncherViewModel
import dev.xdark.aethertv.ui.theme.TvOsTheme
import dev.xdark.aethertv.vidda.AccessibilityHealer
import dev.xdark.aethertv.vidda.AetherAccessibilityService
import dev.xdark.aethertv.vidda.AetherHealJob

class MainActivity : ComponentActivity() {
    private val viewModel: LauncherViewModel by viewModels()

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        viewModel.refreshVoiceEnvironment()
        if (granted) {
            viewModel.showToast("Доступ к микрофону выдан ✓")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        hideSystemBars()

        setContent {
            TvOsTheme {
                HomeScreen(
                    viewModel = viewModel,
                    onRequestMicPermission = { requestMicPermissionIfNeeded() },
                )
            }
        }
        // Eliminate redundant 1080p window background overdraw on TV GPU
        window.setBackgroundDrawable(null)
        if (!AccessibilityHealer.isDisabledByUser(this)) {
            AetherHealJob.schedulePeriodic(this)
            AetherHealJob.scheduleCheckSoon(this, delayMs = 2_000L)
            AccessibilityHealer.ensureRunningAsync(this, delayMs = 600L)
            AccessibilityHealer.bootstrapPermissionsViaAdbAsync(this)
        }
        handleIncomingIntent(intent)
    }

    private fun requestMicPermissionIfNeeded() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            runCatching { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        if (!AccessibilityHealer.isDisabledByUser(this)) {
            AccessibilityHealer.ensureRunningAsync(this, delayMs = 300L)
        }
        viewModel.onHomeResumed()
        viewModel.refreshInputs()
        viewModel.refreshTvMedia(offerAuth = false)
    }

    override fun onPause() {
        viewModel.onHomePaused()
        super.onPause()
    }

    override fun dump(
        prefix: String,
        fd: java.io.FileDescriptor?,
        writer: java.io.PrintWriter,
        args: Array<out String>?,
    ) {
        super.dump(prefix, fd, writer, args)
        runCatching {
            writer.println("AETHER_ADB_PUBKEY=${viewModel.getAdbPublicKey()}")
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent?.getBooleanExtra(AetherAccessibilityService.EXTRA_OPEN_SEARCH, false) == true) {
            val prefill = intent.getStringExtra(AetherAccessibilityService.EXTRA_SEARCH_QUERY).orEmpty()
            intent.removeExtra(AetherAccessibilityService.EXTRA_OPEN_SEARCH)
            intent.removeExtra(AetherAccessibilityService.EXTRA_SEARCH_QUERY)
            viewModel.openQuickSearch(prefill)
        }
        if (intent?.getBooleanExtra(AetherAccessibilityService.EXTRA_START_SCREENSAVER, false) == true) {
            intent.removeExtra(AetherAccessibilityService.EXTRA_START_SCREENSAVER)
            viewModel.openScreensaver()
        }
        if (intent?.getBooleanExtra(AetherAccessibilityService.EXTRA_RETURN_HOME, false) == true) {
            intent.removeExtra(AetherAccessibilityService.EXTRA_RETURN_HOME)
            viewModel.returnToHomeDock()
        }
        if (intent?.getBooleanExtra("aether_open_wizard", false) == true) {
            intent.removeExtra("aether_open_wizard")
            viewModel.openSetupWizard()
        }
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }
}
