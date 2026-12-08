package com.coblax.examlock.ui.admin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coblax.examlock.AdminAuth
import com.coblax.examlock.i18n.tr
import kotlinx.coroutines.*

@Composable
internal fun DeviceAdminPasswordEditor() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var expanded by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var replacement by remember { mutableStateOf("") }
    var repeat by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    Column(Modifier.fillMaxWidth().padding(12.dp)) {
        TextButton(enabled = !busy, onClick = {
            expanded = !expanded
            current = ""
            replacement = ""
            repeat = ""
            result = null
        }) { Text(tr("Change this phone's admin password", "Ubah password admin HP ini")) }
        if (expanded) {
            Text(tr("Use 8 to 32 digits. Keep a secure copy. The default password will stop working on this phone.",
                "Gunakan 8 sampai 32 digit. Simpan salinan di tempat aman. Password bawaan akan berhenti berlaku di HP ini."),
                textAlign = TextAlign.Justify)
            PasswordField(current, tr("Current password", "Password saat ini")) { current = it }
            PasswordField(replacement, tr("New password", "Password baru")) { replacement = it }
            PasswordField(repeat, tr("Repeat password", "Ulangi password")) { repeat = it }
            Button(enabled = !busy && current.isNotBlank() && replacement.matches(Regex("[0-9]{8,32}")) &&
                replacement == repeat && replacement != current, onClick = {
                busy = true
                val old = current
                val next = replacement
                scope.launch {
                    result = withContext(Dispatchers.IO) { AdminAuth.setDevicePassword(context, old, next) }
                    current = ""
                    replacement = ""
                    repeat = ""
                    busy = false
                    expanded = result != true
                }
            }) { Text(tr("Save password now", "Simpan password sekarang")) }
        }
        result?.let { Text(if (it) tr("Password updated.", "Password diperbarui.")
            else tr("Check the password or reopen Secret Admin.", "Periksa password atau buka kembali Secret Admin.")) }
    }
}

@Composable
private fun PasswordField(value: String, label: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        visualTransformation = PasswordVisualTransformation())
}
