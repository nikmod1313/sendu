package app.sendu.ui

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
    Scaffold(
        topBar = {
            TopAppBar(title = { Text("Settings") }, navigationIcon = { TextButton(onClick = onBack) { Text("Back") } })
        },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).padding(16.dp)) {
            Text("Upload photos after", style = MaterialTheme.typography.titleMedium)
            Text(
                "Gives you time to remove a photo before it leaves your phone.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            BufferMode.entries.forEach { mode ->
                Choice(mode.label, buffer == mode) { vm.setBufferMode(mode) }
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text("End a memory automatically after", style = MaterialTheme.typography.titleMedium)
            listOf(2, 4, 8, 12).forEach { h -> Choice("$h hours", autoEnd == h) { vm.setAutoEndHours(h) } }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text("Camera button", style = MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Show it whenever your camera opens")
                    Text(
                        "Needs Usage access, used only to notice your camera app. Without it, open the camera from Sendu or its Quick Settings tile.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = autoDetect, onCheckedChange = { on ->
                    if (on && !ForegroundAppDetector(context).hasAccess()) {
                        context.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS))
                    }
                    vm.setAutoDetect(on)
                })
            }
            HorizontalDivider(Modifier.padding(vertical = 16.dp))
            Text("Account", style = MaterialTheme.typography.titleMedium)
            Text(
                vm.account.phoneNumber()?.let { "Signed in as $it" } ?: "Developer build (no sign-in)",
                color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 4.dp),
            )
            if (vm.account.usesFirebase) {
                TextButton(onClick = { confirm = Confirm.SIGN_OUT }) { Text("Sign out") }
            }
            TextButton(onClick = { confirm = Confirm.DELETE }) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
        Modifier.fillMaxWidth().selectable(selected, onClick = onClick, role = Role.RadioButton).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}
