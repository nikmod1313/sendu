package app.sendu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.SwitchDefaults
import androidx.compose.ui.draw.clip
import app.sendu.R
import app.sendu.ui.design.Engraving
import app.sendu.ui.design.MarginLink
import app.sendu.ui.design.Palette
import app.sendu.ui.design.PaperBackground
import app.sendu.ui.design.SectionHeader
import app.sendu.ui.design.Type

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import android.content.Intent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalContext
import app.sendu.overlay.ForegroundAppDetector
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.sendu.settings.BufferMode

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(vm: HomeViewModel, onBack: () -> Unit, onSignedOut: () -> Unit) {
    BackHandler(onBack = onBack)
    val buffer by vm.settings.bufferMode.collectAsStateWithLifecycle()
    val autoEnd by vm.settings.autoEndHours.collectAsStateWithLifecycle()
    var confirm by remember { mutableStateOf<Confirm?>(null) }
    val autoDetect by vm.settings.autoDetect.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var error by remember { mutableStateOf<String?>(null) }
    PaperBackground {
        Engraving(R.drawable.col_heart_lungs, Modifier.align(Alignment.TopEnd).size(190.dp).offset(x = 50.dp, y = 30.dp), alpha = 0.18f)
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            MarginLink("← back", onBack)
            Text("SETTINGS", style = Type.Title, color = Palette.Ink)
            Text("the small print", style = Type.ScriptSmall, color = Palette.SlateDeep, modifier = Modifier.offset(x = 40.dp, y = (-6).dp))

            Spacer(Modifier.height(18.dp))
            SectionHeader("Upload after", "time to change your mind")
            BufferMode.entries.forEach { mode -> Choice(mode.label, buffer == mode) { vm.setBufferMode(mode) } }

            Spacer(Modifier.height(22.dp))
            SectionHeader("End by itself", "after")
            listOf(2, 4, 8, 12).forEach { h -> Choice("$h hours", autoEnd == h) { vm.setAutoEndHours(h) } }

            Spacer(Modifier.height(22.dp))
            SectionHeader("Camera seal")
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Appear whenever my camera opens", style = Type.Body, color = Palette.Ink)
                    Text(
                        "Needs Usage access, used only to notice your camera app. Without it, open the camera from Sendu or its Quick Settings tile.",
                        style = Type.BodySmall, color = Palette.InkSoft, modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = autoDetect,
                    onCheckedChange = { on ->
                        if (on && !ForegroundAppDetector(context).hasAccess()) {
                            context.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
                        }
                        vm.setAutoDetect(on)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Palette.Cream, checkedTrackColor = Palette.Ink,
                        uncheckedThumbColor = Palette.InkSoft, uncheckedTrackColor = Palette.CreamDeep, uncheckedBorderColor = Palette.InkSoft,
                    ),
                )
            }

            Spacer(Modifier.height(22.dp))
            SectionHeader("Server", "for testing")
            var address by remember { mutableStateOf(vm.serverAddress()) }
            var saved by remember { mutableStateOf<String?>(null) }
            Text(
                "Paste your tunnel address after restarting it. Waiting photos are sent again straight away.",
                style = Type.BodySmall, color = Palette.InkSoft, modifier = Modifier.padding(top = 10.dp),
            )
            app.sendu.ui.design.InkField(
                address, { address = it.trim(); saved = null }, "https://…trycloudflare.com", Modifier.fillMaxWidth(), style = Type.Body,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                MarginLink("save address", { saved = if (vm.setServerAddress(address)) "saved, retrying uploads" else "that isn't a web address" })
                saved?.let { Text("  $it", style = Type.BodySmall, color = Palette.InkSoft) }
            }

            Spacer(Modifier.height(22.dp))
            SectionHeader("Account")
            Text(
                vm.account.phoneNumber()?.let { "Signed in as $it" } ?: "Developer build, no sign-in",
                style = Type.Body, color = Palette.InkSoft, modifier = Modifier.padding(top = 10.dp),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                if (vm.account.usesFirebase) MarginLink("sign out", { confirm = Confirm.SIGN_OUT })
                MarginLink("delete account", { confirm = Confirm.DELETE }, color = Palette.Vermilion)
            }
            error?.let { Text(it, style = Type.BodySmall, color = Palette.Vermilion) }
            Spacer(Modifier.height(40.dp))
        }
    }

    when (confirm) {
        Confirm.SIGN_OUT -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Sign out?") },
            text = { Text("This ends any live memory and removes Sendu's data from this phone. Links you already sent keep working.") },
            confirmButton = { TextButton(onClick = { confirm = null; vm.signOut(onSignedOut) }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
        Confirm.DELETE -> AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete your account?") },
            text = { Text("Every memory you've shared is deleted from Sendu's servers and all your links stop working. Photos in your gallery are not touched. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = { confirm = null; vm.deleteAccount(onSignedOut) { error = it } }) {
                    Text("Delete everything", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
        null -> Unit
    }
}

private enum class Confirm { SIGN_OUT, DELETE }

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // An inked ring, filled like a ticked box on a form
        Box(Modifier.size(18.dp).border(1.dp, Palette.Ink, CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(Palette.Vermilion))
        }
        Text(label, style = Type.Body, color = Palette.Ink, modifier = Modifier.padding(start = 14.dp))
    }
}
