package com.coblax.examlock.ui.dialog

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.ui.theme.UiStatusTone

internal object TelegramDisclosureDialogTestTags {
    const val Dialog = "telegram_audit_disclosure_dialog"
}

@Composable
internal fun TelegramAuditProminentDisclosureDialog(
    onAgree: () -> Unit,
    onDecline: () -> Unit,
    modifier: Modifier = Modifier
) {
    AppAlertDialog(
        tone = UiStatusTone.Info,
        icon = Icons.Rounded.Info,
        title = tr(
            "Exam audit & diagnostics notice",
            "Pemberitahuan audit & diagnostik ujian"
        ),
        message = tr(
            "During the exam, CBX Lock monitors exam security and sends violation audit reports to the school's exam proctor channel via Telegram when a security violation occurs or when you send a diagnostic report (queued temporarily on this device if offline until internet reconnects).\n\nReports include participant identity from the exam portal (name, ID/username, class, room), device model and Android version, exam security status, relevant security package indicators, one-way clipboard hash (never clipboard text), and exam-area distance (never exact GPS coordinates or Wi-Fi SSID/BSSID).",
            "Selama ujian berlangsung, CBX Lock memantau keamanan ujian dan mengirimkan laporan audit pelanggaran ke kanal pengawas ujian sekolah melalui Telegram saat terjadi pelanggaran keamanan atau saat Anda mengirim laporan diagnostik (disimpan sementara di perangkat bila offline hingga internet kembali tersambung).\n\nLaporan mencakup identitas peserta dari portal ujian (nama, ID/username, kelas, ruang), tipe perangkat dan versi Android, status keamanan ujian, indikator paket keamanan terkait, hash satu arah clipboard (tanpa isi teks clipboard), serta jarak area ujian (tanpa koordinat GPS presisi maupun Wi-Fi SSID/BSSID)."
        ),
        nextStep = tr(
            "Choose whether to send exam audit reports to Telegram for this session. You can continue with local security monitoring only. A parent, guardian, or authorized school representative should assist minors with this decision.",
            "Pilih apakah laporan audit sesi ini dikirim ke Telegram. Anda bisa melanjutkan dengan pemantauan keamanan lokal saja. Orang tua, wali, atau perwakilan sekolah yang berwenang perlu mendampingi peserta di bawah umur dalam keputusan ini."
        ),
        dismissible = false,
        primaryAction = AppAlertAction(
            label = tr("Agree & continue", "Setuju & lanjutkan"),
            onClick = onAgree
        ),
        secondaryActions = listOf(
            AppAlertAction(
                label = tr("Continue locally", "Lanjutkan secara lokal"),
                onClick = onDecline
            )
        ),
        modifier = modifier.testTag(TelegramDisclosureDialogTestTags.Dialog)
    )
}
