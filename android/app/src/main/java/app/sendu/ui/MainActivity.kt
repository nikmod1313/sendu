package app.sendu.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import app.sendu.auth.LoginScreen
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val vm: HomeViewModel by viewModels()
    /** Set when a notification asks to open a specific memory (e.g. "ready to share"). */
    private var requestedMemory by mutableStateOf<String?>(null)
    private var signedIn by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Printed-paper app: always dark status/nav icons on the cream page.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        signedIn = vm.account.isSignedIn()
        if (signedIn) vm.resumeIfLive() // a live memory survives process death: bring its service and notification back
        requestedMemory = intent.getStringExtra(EXTRA_OPEN_MEMORY)
        if (intent.getBooleanExtra(EXTRA_ASK_CONTACTS, false)) askContacts.launch(android.Manifest.permission.READ_CONTACTS)
        setContent {
            SenduTheme {
                var openMemory by rememberSaveable { mutableStateOf<String?>(null) }
                var showSettings by rememberSaveable { mutableStateOf(false) }
                requestedMemory?.let {
                    openMemory = it
                    showSettings = false
                    requestedMemory = null
                }
                when {
                    !signedIn -> LoginScreen(this, onSignedIn = { signedIn = true })
                    showSettings -> SettingsScreen(vm, onBack = { showSettings = false }, onSignedOut = {
                        showSettings = false
                        openMemory = null
                        signedIn = vm.account.isSignedIn()
                    })
                    openMemory != null -> MemoryScreen(vm, openMemory!!, onBack = { openMemory = null })
                    else -> HomeScreen(
                        vm = vm, openCamera = ::openCamera, openAppSettings = ::openAppSettings,
                        openMemory = { openMemory = it }, openSettings = { showSettings = true },
                        openCameraWithSendu = ::openCameraWithSendu,
                    )
                }
            }
        }
    }

    private val askContacts = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(EXTRA_ASK_CONTACTS, false)) askContacts.launch(android.Manifest.permission.READ_CONTACTS)
        intent.getStringExtra(EXTRA_OPEN_MEMORY)?.let { requestedMemory = it }
    }

    /** Camera with the Sendu handle ready; the memory is started from the handle. */
    private fun openCameraWithSendu() {
        startActivity(Intent(this, app.sendu.tile.LaunchCameraActivity::class.java))
    }

    private fun openCamera() {
        try {
            startActivity(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        }
    }

    private fun openAppSettings() {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
    }

    companion object {
        const val EXTRA_OPEN_MEMORY = "openMemory"
        /** Sent by the camera overlay, which can't show a permission dialog itself. */
        const val EXTRA_ASK_CONTACTS = "askContacts"
    }
}
