package com.coblax.examlock.ui.exam

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.model.ExamBatteryStatus
import com.coblax.examlock.model.NetworkReadinessStatus
import com.coblax.examlock.ui.dialog.AppAlertAction
import com.coblax.examlock.ui.dialog.AppAlertDialogContent
import com.coblax.examlock.ui.theme.AppColors
import com.coblax.examlock.ui.theme.UiStatusTone
import com.coblax.examlock.ui.theme.UiTokens

internal data class ExamRuntimeChromeState(
    val examSessionStarted: Boolean,
    val examDisplayName: String,
    val loadingProgress: Float,
    val webViewErrorMessage: String?,
    val hasFullscreenCustomView: Boolean,
    val useBuiltInExamKeyboard: Boolean,
    val showBuiltInExamKeyboard: Boolean,
    @Suppress("unused")
    val hasEditableFocus: Boolean,
    val builtInKeyboardShiftEnabled: Boolean,
    val networkStatus: NetworkReadinessStatus,
    val serverStatus: ExamServerFooterStatus,
    val batteryStatus: ExamBatteryStatus,
    val shieldStatus: ExamFooterShieldStatus,
    /** Who the exam site says is signed in, for the proctor info sheet; null until known. */
    val participantName: String? = null,
    val participantGroup: String? = null,
    /** Stalls in a row on the page that failed; 0 when the failure was not a stall. */
    val stallAttempt: Int = 0,
    /** The latest stall's evidence, once collected. */
    val stallReport: ExamStallReport? = null
)

internal data class ExamRuntimeChromeActions(
    val onRetryLoading: () -> Unit,
    val onRefreshPage: () -> Unit,
    val onGoHome: () -> Unit,
    val onTextKey: (String) -> Unit,
    val onBackspace: () -> Unit,
    val onShowProctorInfo: () -> Unit,
    val onEnter: () -> Unit,
    val onSpace: () -> Unit,
    val onShiftToggle: () -> Unit,
    /** Ends the exam session and restarts the app process (after a stall). */
    val onRestartApp: () -> Unit = {},
    /** Runs [ExamSiteInfoProbeScript] on the exam page; null when there is no page. */
    val probeExamSite: ((String?) -> Unit) -> Unit = { it(null) },
    /** The built-in keyboard's close button. */
    val onDismissKeyboard: () -> Unit = {},
    /** Telegram help from the stall card: the page cannot reach the exam server's reports. */
    val onRequestStallHelp: () -> Unit = {}
)

/**
 * Page-load failure card, drawn over the WebView area. Same look as the exam popups,
 * but inline so it never takes window focus.
 */
@Composable
internal fun ExamWebErrorOverlay(
    examDisplayName: String,
    errorMessage: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    stallAttempt: Int = 0,
    stallReport: ExamStallReport? = null,
    onRestartApp: () -> Unit = {},
    onSendHelp: () -> Unit = {}
) {
    val reload = AppAlertAction(tr("Reload", "Muat ulang"), onRetry)
    val restart = AppAlertAction(tr("Restart app", "Mulai ulang aplikasi"), onRestartApp)
    // After a stall, restarting the app is offered; from the second stall on it leads,
    // since reloading inside the same app process waits on the same hung connection.
    val (primary, others) = when {
        stallAttempt >= 2 -> restart to listOf(reload)
        stallAttempt == 1 -> reload to listOf(restart)
        else -> reload to emptyList()
    }
    // A stalled page is when the exam server cannot be relied on to record anything.
    val secondary = if (stallAttempt > 0 && com.coblax.examlock.ui.LocalTelegramDiagnosticsEnabled.current) {
        others + AppAlertAction(tr("Send help via Telegram", "Kirim bantuan via Telegram"), onSendHelp)
    } else {
        others
    }
    AppAlertDialogContent(
        tone = UiStatusTone.Danger,
        icon = Icons.Rounded.CloudOff,
        title = tr("Exam page could not load", "Halaman ujian belum berhasil dimuat"),
        badge = examDisplayName.ifBlank { null },
        message = errorMessage?.takeIf { it.isNotBlank() } ?: tr(
            "Check the connection, then try again.",
            "Periksa koneksi, lalu coba lagi."
        ),
        primaryAction = primary,
        secondaryActions = secondary,
        modifier = modifier,
        extraContent = if (stallAttempt > 0) {
            { ExamStallLogPanel(stallReport) }
        } else {
            null
        }
    )
}

/**
 * The stall's log, in the open, so the student or proctor can photograph it. The exam
 * server's name and address are left out; the full line is in Secret Admin.
 */
@Composable
private fun ExamStallLogPanel(report: ExamStallReport?) {
    val colors = AppColors.current
    val language = com.coblax.examlock.i18n.LocalUiLanguage.current
    val lines = report?.let {
        buildExamStallSummaryLines(
            report = it,
            language = language,
            clockText = java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.ROOT)
                .format(java.util.Date(it.wallClockMs))
        )
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(ExamRuntimeUiTestTags.StallLog)
            .clip(RoundedCornerShape(12.dp))
            .background(colors.surfaceSoft)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = "Log · EXAM_PAGE_STALLED",
            color = colors.textSecondary,
            style = com.coblax.examlock.ui.theme.AppTextStyles.label.copy(fontWeight = FontWeight.SemiBold)
        )
        if (lines == null) {
            Text(
                text = tr("Checking the network…", "Memeriksa jaringan…"),
                color = colors.textSecondary,
                style = com.coblax.examlock.ui.theme.AppTextStyles.diagnostic
            )
        } else {
            lines.forEach { line ->
                Text(
                    text = line,
                    color = colors.textPrimary,
                    style = com.coblax.examlock.ui.theme.AppTextStyles.diagnostic
                )
            }
        }
    }
}




/**
 * Full-screen overlay shown while screen pinning is being activated.
 * Blocks touches on the screen behind it — prevents accidental taps mid-request.
 * No animations: safe for API 24 / 768MB RAM.
 *
 * [onCancel] ends the wait at once. Android 16 shows its pin confirmation without
 * taking window focus, so a "No thanks" there cannot be detected and the overlay
 * would otherwise sit unclosable until the 20 s activation timeout.
 */
@Composable
internal fun PinningActivationOverlay(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xE6101827))
            // Being hit here keeps touches off the screen behind. Only touches nothing
            // inside took are swallowed: consuming every move made the Cancel button drop
            // a real finger's tap (fingers always drift a little) and froze the card's
            // scroll, so on small phones Cancel could not even be reached.
            .pointerInput(Unit) { detectTapGestures { } },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .padding(vertical = 24.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0xFF1A2332))
                .border(1.dp, AppColors.current.goldDark.copy(alpha = 0.30f), RoundedCornerShape(22.dp))
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(AppColors.current.goldDark.copy(alpha = 0.16f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = AppColors.current.goldDark,
                        modifier = Modifier.padding(14.dp).size(36.dp)
                    )
                }
                Text(
                    text = tr("Activating Exam Lock...", "Mengaktifkan Kunci Ujian..."),
                    color = Color.White,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = tr(
                        "Android is setting up secure screen pinning. Follow the steps below carefully.",
                        "Android sedang mengatur screen pinning aman. Ikuti langkah berikut dengan seksama."
                    ),
                    color = Color(0xFFB0BED0),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    textAlign = TextAlign.Justify,
                    modifier = Modifier.fillMaxWidth()
                )
                PinningStep(
                    step = "1",
                    icon = Icons.Rounded.TouchApp,
                    title = tr("Tap \"Got it\" or \"Pin\"", "Ketuk \"Got it\" atau \"Pin\""),
                    desc = tr(
                        "When Android shows a pinning dialog, tap Got it or Pin.",
                        "Saat Android menampilkan dialog pinning, ketuk Got it atau Pin."
                    )
                )
                PinningStep(
                    step = "2",
                    icon = Icons.Rounded.PanTool,
                    title = tr("DO NOT press Home or Recent", "JANGAN tekan Home atau Recent"),
                    desc = tr(
                        "Pressing Home or Recent cancels the process — you must try again.",
                        "Menekan Home atau Recent membatalkan proses — Anda harus mencoba lagi."
                    ),
                    accentColor = AppColors.current.statusDanger
                )
                PinningStep(
                    step = "3",
                    icon = Icons.Rounded.Lock,
                    title = tr("Wait until Screen Pinning is active", "Tunggu sampai Screen Pinning aktif"),
                    desc = tr(
                        "Stay here. Start Exam becomes available after pinning is confirmed.",
                        "Tetap di sini. Mulai Ujian tersedia setelah pinning terkonfirmasi."
                    )
                )
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(UiTokens.RadiusSm))
                        .background(AppColors.current.statusDanger.copy(alpha = 0.16f))
                        .border(1.dp, AppColors.current.statusDanger.copy(alpha = 0.25f), RoundedCornerShape(UiTokens.RadiusSm))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PanTool,
                        contentDescription = null,
                        tint = AppColors.current.statusDanger,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = tr(
                            "Do not touch Home or Recent during this process",
                            "Jangan sentuh Home atau Recent selama proses ini"
                        ),
                        color = AppColors.current.statusDanger,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Justify,
                        modifier = Modifier.weight(1f)
                    )
                }
                Text(
                    text = tr(
                        "Tapped \"No thanks\", or the Android dialog is gone? Cancel and try again.",
                        "Menekan \"No thanks\" atau dialog Android sudah hilang? Batalkan lalu coba lagi."
                    ),
                    color = Color(0xFFB0BED0),
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                    textAlign = TextAlign.Justify,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
                ) {
                    Text(
                        text = tr("Cancel", "Batal"),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun PinningStep(
    step: String,
    icon: ImageVector,
    title: String,
    desc: String,
    accentColor: Color = AppColors.current.goldDark
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = step, color = accentColor, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold)
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(14.dp))
                Text(text = title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
            Text(
                text = desc,
                color = Color(0xFF8DA5BE),
                fontSize = 11.sp,
                lineHeight = 15.sp,
                textAlign = TextAlign.Justify,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
