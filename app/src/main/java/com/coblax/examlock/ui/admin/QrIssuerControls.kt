package com.coblax.examlock.ui.admin

import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.coblax.examlock.AdminAuth
import com.coblax.examlock.AdminAuthSession
import com.coblax.examlock.ExamQrIssuer
import com.coblax.examlock.i18n.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun QrAdminApproval(onDismiss: () -> Unit, onApproved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var password by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    AdminPasswordDialog(password, if (failed) tr("Access denied.", "Akses ditolak.") else null,
        onPasswordChange = { password = it; failed = false },
        onConfirm = {
            if (!busy) {
                busy = true
                val input = password
                scope.launch {
                    val ok = withContext(Dispatchers.Default) { AdminAuth.verify(context, input, issueSession = false) }
                    password = ""
                    busy = false
                    failed = !ok
                    if (ok) onApproved()
                }
            }
        },
        onDismiss = onDismiss
    )
}

@Composable
internal fun TrustedIssuerControl() {
    val context = LocalContext.current
    var issuer by remember { mutableStateOf(ExamQrIssuer.trusted(context)) }
    var failed by remember { mutableStateOf(false) }
    issuer?.let {
        Text(tr("Trusted QR issuer", "Penerbit QR tepercaya") + "\n" + it)
        TextButton(onClick = {
            failed = !AdminAuthSession.hasActiveToken() || !ExamQrIssuer.trust(context, null)
            if (!failed) issuer = null
        }) { Text(tr("Remove trust", "Cabut kepercayaan")) }
        if (failed) Text(tr("Reopen Secret Admin and retry.", "Buka kembali Secret Admin dan coba lagi."))
    }
}
