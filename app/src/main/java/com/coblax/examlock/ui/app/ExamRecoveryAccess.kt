package com.coblax.examlock.ui.app

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coblax.examlock.ExamQrPayload
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.persistence.ExamStallLogStore
import com.coblax.examlock.persistence.recoveryScope

@Composable
internal fun recoveryAccessGranted(payload: ExamQrPayload, onExit: () -> Unit): Boolean {
    val context = LocalContext.current
    val scope = remember(payload) { recoveryScope(payload) }
    val pending = remember(scope) { ExamStallLogStore.pendingScope(context) } ?: return true
    var granted by remember(scope) { mutableStateOf(false) }
    var discard by remember(scope) { mutableStateOf(false) }
    var code by remember(scope) { mutableStateOf("") }
    var failed by remember(scope) { mutableStateOf(false) }
    DisposableEffect(scope) { onDispose { ExamStallLogStore.lockRecovery() } }
    if (granted) return true
    AlertDialog(
        onDismissRequest = onExit,
        title = { Text(tr("Exam recovery", "Pemulihan ujian"), Modifier.fillMaxWidth(), textAlign = TextAlign.Center) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(when {
                    discard -> tr("Starting fresh can erase unsent answers. Continue only if the previous session is no longer needed.",
                        "Memulai sesi baru bisa menghapus jawaban yang belum terkirim. Lanjutkan hanya jika sesi sebelumnya sudah tidak diperlukan.")
                    pending != scope -> tr("Another exam is waiting for recovery. Go back and open the original exam to keep unsent answers.",
                        "Ada ujian lain yang menunggu pemulihan. Kembali dan buka ujian semula untuk mempertahankan jawaban yang belum terkirim.")
                    else -> tr("Enter the six digits shown before restart.", "Masukkan enam digit yang muncul sebelum aplikasi dimulai ulang.")
                }, textAlign = TextAlign.Justify)
                if (!discard && pending == scope) {
                    OutlinedTextField(code, { code = it.filter(Char::isDigit).take(6); failed = false },
                        singleLine = true, visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        label = { Text(tr("Recovery code", "Kode pemulihan")) })
                    if (failed) Text(tr("Check the code and retry in five seconds. Recovery expires after 30 minutes.",
                        "Periksa kode dan coba lagi dalam lima detik. Pemulihan berlaku 30 menit."))
                }
                if (!discard) TextButton(onClick = { discard = true }) {
                    Text(tr("Start a new session", "Mulai sesi baru"))
                }
            }
        },
        confirmButton = {
            if (discard) Button(onClick = { ExamStallLogStore.forgetRecovery(context); granted = true }) {
                Text(tr("Discard recovery", "Batalkan pemulihan"))
            } else if (pending == scope) Button(enabled = code.length == 6, onClick = {
                granted = ExamStallLogStore.unlock(context, scope, code)
                failed = !granted
                code = ""
            }) { Text(tr("Resume", "Lanjutkan")) }
        },
        dismissButton = { TextButton(onClick = { if (discard) discard = false else onExit() }) {
            Text(tr("Back", "Kembali"))
        } }
    )
    return false
}
