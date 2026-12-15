package dev.anox.remote

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.lifecycle.lifecycleScope
import dev.anox.remote.debug.GestureSelfTest
import dev.anox.remote.net.AnoxClient
import dev.anox.remote.net.TrustedDevices
import dev.anox.remote.ui.onboarding.SplashOverlay
import dev.anox.remote.ui.system.AppSettings
import dev.anox.remote.ui.theme.AnoxColor
import dev.anox.remote.ui.theme.AnoxTheme
import dev.anox.remote.ui.theme.LauncherIconVariant
import dev.anox.remote.ui.theme.applyLauncherIcon
import dev.anox.remote.ui.theme.resolveLauncherIconVariant
import dev.anox.remote.ui.touchpad.TouchpadScreen
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.launch
import org.json.JSONObject

class MainActivity : ComponentActivity() {

    private val client = AnoxClient()
    private val hwVolSeq = AtomicInteger(20_000)
    private var hardwareVolumeEnabled = true
    private var pendingIconVariant: LauncherIconVariant? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Anox)
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        client.attachContext(this)
        val prefs = getSharedPreferences("anox", Context.MODE_PRIVATE)

        setContent {
            var appSettings by remember { mutableStateOf(AppSettings.load(prefs)) }
            var orientationOverride by remember { mutableStateOf<Int?>(null) }
            hardwareVolumeEnabled = appSettings.hardwareVolumeButtons
            client.autoReconnect = appSettings.autoReconnect

            LaunchedEffect(appSettings.keepScreenOn) {
                if (appSettings.keepScreenOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(appSettings.lockPortrait, orientationOverride) {
                requestedOrientation = orientationOverride ?: if (appSettings.lockPortrait) {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                }
            }

            AnoxTheme(
                themeMode = appSettings.themeMode,
                themePack = appSettings.themePack,
                themeAccent = appSettings.themeAccent,
                oledBlack = appSettings.oledBlack,
                surfaceStyle = appSettings.surfaceStyle,
                glassLook = appSettings.glassLook,
                cornerStyle = appSettings.cornerStyle,
                density = appSettings.density,
                textSize = appSettings.textSize,
                motionLevel = appSettings.motionLevel,
                liveBackground = appSettings.liveBackground,
                reducedMotionOverride = appSettings.reducedMotion,
            ) {
                val targetIconVariant = remember(appSettings.themePack, appSettings.themeAccent, AnoxColor.Accent) {
                    resolveLauncherIconVariant(appSettings.themePack, appSettings.themeAccent, AnoxColor.Accent)
                }
                pendingIconVariant = targetIconVariant
                LaunchedEffect(targetIconVariant) {
                    kotlinx.coroutines.delay(900)
                    applyLauncherIcon(applicationContext, targetIconVariant)
                }
                var showSplash by remember { mutableStateOf(true) }
                var revealProgress by remember { mutableFloatStateOf(0f) }
                Box(modifier = Modifier.fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val t = if (showSplash) revealProgress else 1f
                                val s = 0.978f + 0.022f * t
                                scaleX = s
                                scaleY = s
                                alpha = 0.35f + 0.65f * t
                            },
                    ) {
                        TouchpadScreen(
                            client = client,
                            appSettings = appSettings,
                            onAppSettingsChange = { next ->
                                appSettings = next
                                next.save(prefs)
                            },
                            onOrientationOverride = { orientationOverride = it },
                        )
                    }
                    if (showSplash) {
                        SplashOverlay(
                            reducedMotion = appSettings.reducedMotion == true,
                            onRevealProgress = { revealProgress = it },
                            onFinished = { showSplash = false },
                        )
                    }
                }
            }
        }

        // Debug/automation entry: `am start ... --es host 10.0.0.5 --es code ABCD-EF`.
        val host = intent?.getStringExtra(EXTRA_HOST)
        val code = intent?.getStringExtra(EXTRA_CODE)
        if (!host.isNullOrBlank() && !code.isNullOrBlank()) {
            prefs.edit().putString("host", host).apply()
            client.pair(
                host = host,
                code = code,
                deviceId = TrustedDevices.deviceId(this),
            )
        }

        // Debug-only gesture harness; impossible to reach in a release build.
        val scenario = intent?.getStringExtra(GestureSelfTest.EXTRA)
        val debuggable = applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (debuggable && !scenario.isNullOrBlank()) {
            lifecycleScope.launch { GestureSelfTest.run(this@MainActivity, scenario) }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (hardwareVolumeEnabled && client.state.value is AnoxClient.State.Paired) {
            val mediaKey = when (keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> "volume_up"
                KeyEvent.KEYCODE_VOLUME_DOWN -> "volume_down"
                else -> null
            }
            if (mediaKey != null) {
                client.runActions(
                    hwVolSeq.incrementAndGet(),
                    listOf(JSONObject().put("kind", "media").put("key", mediaKey)),
                )
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        pendingIconVariant?.let { applyLauncherIcon(applicationContext, it) }
        super.onStop()
    }

    override fun onDestroy() {
        client.disconnect()
        // The service exists to keep this process alive while it holds a session. Once the
        // activity is gone there is nothing to keep alive, and a wake lock without a user
        // is just battery drain.
        SessionService.stop(this)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_HOST = "host"
        const val EXTRA_CODE = "code"
    }
}
