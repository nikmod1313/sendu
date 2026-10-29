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
import app.sendu.ui.design.GhostButton
import app.sendu.ui.design.InkButton
import app.sendu.ui.design.Label
import app.sendu.ui.design.Palette
import app.sendu.ui.design.Type
import app.sendu.ui.design.roman
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width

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

    Column(Modifier.fillMaxWidth().border(1.dp, Palette.InkFaint).padding(18.dp)) {
        Label("The camera button")
        Text("START FROM YOUR CAMERA", style = Type.Heading, color = Palette.Ink, modifier = Modifier.padding(top = 4.dp))
        Text(
            "A small wax seal sits beside your camera's shutter. Swipe it up, choose who it's for, and shoot.",
            style = Type.Body, color = Palette.InkSoft, modifier = Modifier.padding(top = 6.dp),
        )
        var n = 0
        if (!overlay) {
            Step(roman(++n), "Let the seal appear over your camera. It never covers the camera's own buttons.") {
                InkButton("Allow camera button", { context.startActivity(CameraSetup.overlaySettings(context)) })
                Text(
                    "If Android says “Restricted setting”: open Sendu's App info, tap ⋮ at the top, " +
                        "choose “Allow restricted settings”, then switch it on.",
                    style = Type.BodySmall, color = Palette.InkSoft, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (!contacts) {
            Step(roman(++n), "Let your people appear as bubbles. Contacts never leave your phone.") {
                InkButton("Allow contacts", { contactsLauncher.launch(Manifest.permission.READ_CONTACTS) })
            }
        }
        if (Build.VERSION.SDK_INT >= 33 && !tileAsked) {
            Step(roman(++n), "Add Sendu to Quick Settings: one tap opens your camera with the seal ready.") {
                GhostButton("Add to Quick Settings", {
                    CameraSetup.requestTile(context)
                    tileAsked = true
                    prefs.edit().putBoolean("tile_asked", true).apply()
                })
            }
        }
    }
}

/** A numbered caption, as under a plate: Roman numeral, text, then its action. */
@Composable
private fun Step(numeral: String, text: String, action: @Composable () -> Unit) {
    Row(Modifier.padding(top = 16.dp)) {
        Text(numeral, style = Type.Heading, color = Palette.Vermilion, modifier = Modifier.width(34.dp))
        Column(Modifier.weight(1f)) {
            Text(text, style = Type.Body, color = Palette.Ink)
            Spacer(Modifier.height(8.dp))
            action()
        }
    }
}
