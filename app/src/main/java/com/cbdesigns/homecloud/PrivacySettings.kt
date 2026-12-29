package com.cbdesigns.homecloud

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

@Composable
internal fun PrivacySettings() {
    var open by rememberSaveable { mutableStateOf(false) }
    Heading("Privacy")
    OutlinedButton({ open = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Text("How HomeCloud uses your data")
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Your data") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("The camera reads your pairing QR on this phone. HomeCloud encrypts the saved connection using Android Keystore.")
                Text("Folder access lets HomeCloud read your chosen files. Backups send names, sizes, timestamps and original files, including embedded location data if present, to your paired NAS over HTTPS.")
                Text("Android may grant access beyond the folders you select. HomeCloud backs up only rule folders and preserves embedded locations, including GPS, on the NAS. Anyone with access to the copies can see those details. HomeCloud does not track your current location.")
                Text("Use a separate NAS destination for each rule. Backups send SHA-256 checksums to verify files. Name conflicts keep both versions. Check your copies before deleting originals.")
                Text("Automatic backups can run without a prompt when enabled. Activity keeps up to 40 entries on this phone, including backup filenames, file sizes, modification times and transfer results. You can clear them on the Activity tab. Copying diagnostics puts the report on your clipboard.")
                Text("Update checks contact GitHub, which can see your IP address. Automatic checks are optional. NAS credentials and file details are never included in these requests.")
                Text("Forget server clears pairing, rules and activity here. Revoke the device on the NAS too. Backup files and downloaded copies stay in place.")
            }
        },
        confirmButton = { TextButton({ open = false }) { Text("Done") } }
    )
}
