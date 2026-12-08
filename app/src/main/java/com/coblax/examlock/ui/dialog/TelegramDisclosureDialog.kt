package com.coblax.examlock.ui.dialog

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.ui.theme.UiStatusTone

internal object TelegramDisclosureDialogTestTags {
    const val Dialog = "telegram_help_confirmation_dialog"
}

@Composable
internal fun TelegramHelpConfirmationDialog(
    sectionLabel: String,
    onSend: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppAlertDialog(
        tone = UiStatusTone.Info,
        icon = Icons.Rounded.Info,
        title = tr(
            "Send help report via Telegram?",
            "Kirim laporan bantuan via Telegram?"
        ),
        message = tr(
            "Send the $sectionLabel check to technical support. It includes the phone model, Android, WebView and CBX versions, related check results and error codes. Names, participant IDs and exam answers are excluded.",
            "Kirim hasil pemeriksaan $sectionLabel ke dukungan teknis. Laporan berisi model HP, versi Android, WebView dan CBX, hasil pemeriksaan terkait, serta kode error. Nama, ID peserta, dan jawaban ujian tidak ikut dikirim."
        ),
        nextStep = tr(
            "If the phone is offline, CBX can retry this report when the connection returns.",
            "Jika HP sedang offline, CBX dapat mengirim ulang laporan saat koneksi kembali."
        ),
        dismissible = false,
        primaryAction = AppAlertAction(
            label = tr("Agree & send", "Setuju & kirim"),
            onClick = onSend
        ),
        secondaryActions = listOf(
            AppAlertAction(
                label = tr("Cancel", "Batal"),
                onClick = onCancel
            )
        ),
        modifier = modifier.testTag(TelegramDisclosureDialogTestTags.Dialog)
    )
}
