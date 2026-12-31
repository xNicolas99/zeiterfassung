package io.github.xnicolas99.zeiterfassung

import android.app.Application
import android.content.*
import android.hardware.biometrics.BiometricPrompt
import android.os.*
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dagger.hilt.android.HiltAndroidApp
import kotlinx.coroutines.*
import org.json.JSONObject
import javax.inject.Inject

@HiltAndroidApp
class WorkLog : Application() {
    @Inject lateinit var store: Ledger
    val jobs = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    override fun onCreate() {
        super.onCreate()
        jobs.launch {
            diagnostics(this@WorkLog)
            reconcileInstallation(this@WorkLog)
            store.flow.collect { rows ->
                runCatching { refreshClock(this@WorkLog, rows) }
                    .onFailure { diagnose(this@WorkLog, DiagnosticEvent.CLOCK_FAILED) }
            }
        }
        scheduleReminders(this)
        scheduleBackup(this)
    }
}

class SystemEvents : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = goAsync()
        val app = context.applicationContext as WorkLog
        app.jobs.launch {
            try {
                when (intent.action) {
                    Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) reconcileInstallation(app)
                        registerPlaces(app)
                        scheduleReminders(app)
                        refreshClock(app,app.store.rows())
                    }
                    Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> if (app.store.rows().isNotEmpty()) app.store.put("TIME",
                        data = JSONObject().put("action",intent.action), source = "System")
                }
            } catch (_: Exception) {
                diagnose(app, DiagnosticEvent.SYSTEM_FAILED)
                prefs(app).edit().putBoolean("systemEventError",true).apply()
            } finally { token.finish() }
        }
    }
}

private const val REQUEST_DONE = "requestDone"

class MainActivity : ComponentActivity() {
    private var locked by mutableStateOf(false)
    private var request by mutableStateOf<Intent?>(null)
    private var prompt: CancellationSignal? = null

    private fun navigation(intent: Intent): Intent {
        val pages = setOf("Heute","Standorte","Updates","Sicherung","Tätigkeiten","Kalender",
            "Diagnose","Zeitachse","Erinnerungen")
        val page = intent.getStringExtra("page")?.takeIf { it in pages }
        val at = intent.getLongExtra("at",0L).takeIf { it.local().year in 1900..2100 } ?: 0L
        return Intent().putExtra("page",page).putExtra("at",at)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        locked = prefs(this).getBoolean("lock",false)
        if (locked) secure(true)
        // Android recreates the activity with its original intent. Open each target only once.
        if (savedInstanceState?.getBoolean(REQUEST_DONE) != true) request = navigation(intent)
        val store = ledger(this)
        registerPlaces(this)
        setContent {
            val rows by store.flow.collectAsStateWithLifecycle(initialValue = emptyList())
            // Keep SAF result launchers alive while the system picker has focus.
            var opened by remember { mutableStateOf(!locked) }
            if (opened) WorkLogScreen(rows,request) { request = null }
            if (locked) {
                Dialog(onDismissRequest = { finish() }, properties = DialogProperties(
                    usePlatformDefaultWidth = false, dismissOnClickOutside = false,
                    securePolicy = SecureFlagPolicy.SecureOn, decorFitsSystemWindows = false
                )) {
                    Surface(Modifier.fillMaxSize()) {
                        Box(contentAlignment = Alignment.Center) {
                            Button({ authenticate { locked = false; opened = true } }) { Text("WorkLog entsperren") }
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        request = navigation(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(REQUEST_DONE,request == null)
    }

    override fun onStop() {
        super.onStop()
        if (prefs(this).getBoolean("lock",false)) locked = true
    }

    private fun secure(on: Boolean) {
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    fun setLock(enabled: Boolean) {
        authenticate {
            prefs(this).edit().putBoolean("lock",enabled).apply()
            secure(enabled)
            if (enabled) {
                clearFenceAlerts(this)
                val notices = getSystemService(android.app.NotificationManager::class.java)
                Nudge.entries.forEach { notices?.cancel(it.notificationId) }
            }
            (application as WorkLog).jobs.launch { refreshClock(application,ledger(application).rows()) }
            tell(if (enabled) "App-Schutz aktiv" else "App-Schutz deaktiviert")
        }
    }

    private fun authenticate(done: () -> Unit) {
        prompt?.cancel()
        val cancel = CancellationSignal()
        prompt = cancel
        val builder = BiometricPrompt.Builder(this).setTitle("WorkLog entsperren")
        if (Build.VERSION.SDK_INT >= 30) {
            val auth = android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG or
                android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
            builder.setAllowedAuthenticators(auth)
        } else if (Build.VERSION.SDK_INT >= 29) {
            @Suppress("DEPRECATION")
            builder.setDeviceCredentialAllowed(true)
        } else builder.setNegativeButton("Abbrechen",mainExecutor) { _,_ -> cancel.cancel() }
        builder.build().authenticate(cancel,mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { done() }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) { tell(errString.toString()) }
        })
    }
}
