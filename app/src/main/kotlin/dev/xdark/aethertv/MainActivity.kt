package dev.xdark.aethertv

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import dev.xdark.aethertv.platform.DevicePlatform
import dev.xdark.aethertv.platform.JmgoAccessibilityController
import dev.xdark.aethertv.platform.JmgoStrLifecycleGuard
import dev.xdark.aethertv.platform.JmgoVoiceAssistantGuard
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
        if (DevicePlatform.isVidda(this)) {
            if (!AccessibilityHealer.isDisabledByUser(this)) {
                AetherHealJob.schedulePeriodic(this)
                AccessibilityHealer.bootstrapPermissionsViaAdbAsync(this)
            }
        } else {
            if (DevicePlatform.isJmgo(this)) {
                JmgoStrLifecycleGuard.install(this)
                val wantOverride = JmgoAccessibilityController.isLauncherOverrideEnabled(this)
                if (wantOverride) {
                    AetherHealJob.schedulePeriodic(this)
                    JmgoAccessibilityController.ensureBoundAsync(this, delayMs = 300L)
                    JmgoVoiceAssistantGuard.syncSuppressionAsync(this, suppress = true)
                } else {
                    AetherHealJob.cancelAll(this)
                }
            } else {
                AetherHealJob.cancelAll(this)
            }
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
        if (DevicePlatform.isVidda(this) && !AccessibilityHealer.isDisabledByUser(this)) {
            AccessibilityHealer.ensureRunningAsync(this, delayMs = 1_500L)
        } else if (DevicePlatform.isJmgo(this)) {
            JmgoStrLifecycleGuard.install(this)
            if (JmgoAccessibilityController.isLauncherOverrideEnabled(this)) {
                JmgoAccessibilityController.ensureBoundAsync(this, delayMs = 500L)
                JmgoVoiceAssistantGuard.syncSuppressionAsync(this, suppress = true)
            }
        }
        viewModel.onHomeResumed()
        viewModel.refreshInputs()
        viewModel.refreshTvMedia(offerAuth = false)
    }

    override fun onPause() {
        viewModel.onHomePaused()
        super.onPause()
    }

    override fun onStop() {
        viewModel.onHomeStopped()
        super.onStop()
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

    @SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (DevicePlatform.isJmgo(this) && event.keyCode == KEYCODE_JMGO_VOICE) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                viewModel.testVoiceSearch()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    companion object {
        private const val KEYCODE_JMGO_VOICE = 609
    }
}
