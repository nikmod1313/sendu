package app.sendu.ui

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.sendu.R
import app.sendu.overlay.OverlayService
import app.sendu.tile.SenduTileService

object CameraSetup {
    fun contactsGranted(c: Context) =
        ContextCompat.checkSelfPermission(c, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED

    fun overlaySettings(c: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /** Android 13+ can add the tile with one system dialog; older versions need the user to edit Quick Settings. */
    fun requestTile(c: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        c.getSystemService(StatusBarManager::class.java).requestAddTileService(
            ComponentName(c, SenduTileService::class.java), "Sendu", Icon.createWithResource(c, R.drawable.ic_tile),
            ContextCompat.getMainExecutor(c),
        ) { }
    }
}

/** One-time setup for the camera button: draw over the camera, see contacts, add the Quick Settings tile. */
@Composable
fun CameraSetupCard() {
    val context = LocalContext.current
    var overlay by remember { mutableStateOf(OverlayService.canShow(context)) }
    var contacts by remember { mutableStateOf(CameraSetup.contactsGranted(context)) }
    val prefs = remember { context.getSharedPreferences("setup", Context.MODE_PRIVATE) }
    var tileAsked by remember { mutableStateOf(prefs.getBoolean("tile_asked", false)) }
    val contactsLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { contacts = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        overlay = OverlayService.canShow(context)
        contacts = CameraSetup.contactsGranted(context)
    }
    if (overlay && contacts && (tileAsked || Build.VERSION.SDK_INT < 33)) return

    Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text("Start memories from your camera", fontWeight = FontWeight.SemiBold)
            Text(
                "A small green Sendu button sits beside your camera's shutter. Swipe it up, pick who it's for, and shoot.",
                Modifier.padding(top = 6.dp),
            )
            if (!overlay) {
                Text(
                    "1. Allow Sendu to display over other apps, so the button can appear on your camera. It never covers the camera's own buttons.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp),
                )
                Button(onClick = { context.startActivity(CameraSetup.overlaySettings(context)) }, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Allow camera button")
                }
            }
            if (!contacts) {
                Text(
                    "2. Allow contacts, so the people you share with show up as bubbles. Contacts never leave your phone.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp),
                )
                Button(onClick = { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) }, modifier = Modifier.padding(top = 6.dp)) {
                    Text("Allow contacts")
                }
            }
            if (Build.VERSION.SDK_INT >= 33 && !tileAsked) {
                Text(
                    "3. Add Sendu to Quick Settings: swipe down, tap Sendu, and your camera opens with the button ready.",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp),
                )
                TextButton(onClick = {
                    CameraSetup.requestTile(context)
                    tileAsked = true
                    prefs.edit().putBoolean("tile_asked", true).apply()
                }) { Text("Add to Quick Settings") }
            }
        }
    }
}
