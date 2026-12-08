package com.coblax.examlock.ui.admin

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.coblax.examlock.BuildConfig
import com.coblax.examlock.i18n.tr
import com.coblax.examlock.persistence.TelegramDestination
import com.coblax.examlock.persistence.TelegramDestinationSource
import com.coblax.examlock.persistence.TelegramDestinationStore
import com.coblax.examlock.persistence.TelegramDiagnosticsConsentStore
import com.coblax.examlock.persistence.UserAgeSession
import com.coblax.examlock.persistence.isValidTelegramDestination
import com.coblax.examlock.runtime.TelegramRetryExecutor
import com.coblax.examlock.ui.theme.AppColors
import com.coblax.examlock.ui.theme.AppTextStyles
import com.coblax.examlock.ui.theme.ScopedUiTokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun TelegramDestinationEditor(storeOverride: TelegramDestinationStore? = null) {
    val context = LocalContext.current
    val store = remember(context, storeOverride) { storeOverride ?: TelegramDestinationStore.get(context) }
    val scope = rememberCoroutineScope()
    var destination by remember { mutableStateOf<TelegramDestination?>(null) }
    // A token is never copied into saved instance state or prefilled from bundled credentials.
    var token by remember { mutableStateOf("") }
    var chatId by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<TelegramConfigurationFeedback?>(null) }

    fun acceptLoaded(value: TelegramDestination) {
        destination = value
        token = ""
        chatId = if (value.source == TelegramDestinationSource.Custom) value.credentials?.chatId.orEmpty() else ""
    }

    LaunchedEffect(store) { acceptLoaded(withContext(Dispatchers.IO) { store.read() }) }

    val savedChatId = if (destination?.source == TelegramDestinationSource.Custom) {
        destination?.credentials?.chatId.orEmpty()
    } else ""
    val dirty = token.isNotEmpty() || chatId != savedChatId
    val tokens = ScopedUiTokens.current
    val actionShape = RoundedCornerShape(tokens.radiusSmall)
    val actionModifier = Modifier.fillMaxWidth().heightIn(min = tokens.touchTarget)
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            when (destination?.source) {
                null -> tr("Loading configuration…", "Memuat konfigurasi…")
                TelegramDestinationSource.Default -> if (destination?.credentials != null) {
                    tr("Using the bundled configuration. The bundled token stays hidden.", "Memakai konfigurasi bawaan. Token bawaan tetap tersembunyi.")
                } else tr("No bundled Telegram destination is available.", "Tujuan Telegram bawaan belum tersedia.")
                TelegramDestinationSource.Custom -> tr("Using the configuration saved on this phone.", "Memakai konfigurasi yang disimpan di HP ini.")
                TelegramDestinationSource.Unavailable -> tr(
                    "The saved configuration cannot be read. Save it again or restore the default before sending.",
                    "Konfigurasi tersimpan tidak dapat dibaca. Simpan ulang atau gunakan bawaan sebelum mengirim."
                )
            },
            modifier = Modifier.fillMaxWidth(),
            style = AppTextStyles.bodyCompact,
            color = AppColors.current.textSecondary,
            textAlign = TextAlign.Justify
        )
        SecretAdminTextField(
            value = token,
            onValueChange = { token = it; feedback = null },
            label = tr("Bot token", "Token bot"),
            supportingText = tr("Enter the new bot token to save a manual configuration.", "Masukkan token bot baru untuk menyimpan konfigurasi manual."),
            visualTransformation = PasswordVisualTransformation(),
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            enabled = !busy && destination != null
        )
        SecretAdminTextField(
            value = chatId,
            onValueChange = { chatId = it; feedback = null },
            label = "Chat ID",
            supportingText = tr("Numeric chat ID or public channel @username.", "Chat ID numerik atau @username kanal publik."),
            autoCorrectEnabled = false,
            enabled = !busy && destination != null
        )
        Text(
            tr(
                "Changing the destination clears old queued reports and reporting consent. The next report needs new consent. Test messages use only the saved configuration and contain no participant diagnostics.",
                "Mengganti tujuan menghapus antrean laporan lama dan persetujuan pelaporan. Laporan berikutnya memerlukan persetujuan baru. Pesan uji hanya memakai konfigurasi tersimpan dan tidak memuat diagnostik peserta."
            ),
            modifier = Modifier.fillMaxWidth(),
            style = AppTextStyles.bodyCompact,
            color = AppColors.current.textSecondary,
            textAlign = TextAlign.Justify
        )
        Button(
            onClick = {
                if (!com.coblax.examlock.AdminAuthSession.hasActiveToken()) {
                    feedback = TelegramConfigurationFeedback.Expired
                    return@Button
                }
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching {
                        check(com.coblax.examlock.AdminAuthSession.hasActiveToken())
                        store.save(token, chatId)
                        store.read()
                    } }
                    result.onSuccess(::acceptLoaded)
                    feedback = if (result.isSuccess) TelegramConfigurationFeedback.Saved else TelegramConfigurationFeedback.Failed
                    busy = false
                }
            },
            enabled = !busy && destination != null && isValidTelegramDestination(token.trim(), chatId.trim()),
            modifier = actionModifier,
            shape = actionShape
        ) { Text(tr("Save Telegram configuration", "Simpan konfigurasi Telegram"), style = AppTextStyles.button) }
        OutlinedButton(
            onClick = {
                if (!com.coblax.examlock.AdminAuthSession.hasActiveToken()) {
                    feedback = TelegramConfigurationFeedback.Expired
                    return@OutlinedButton
                }
                val credentials = destination?.credentials ?: return@OutlinedButton
                val revision = TelegramDiagnosticsConsentStore.currentRevision
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) {
                        TelegramRetryExecutor(maxAttempts = 1).execute(
                            credentials.token, credentials.chatId,
                            "CBX Exam Lock: Telegram configuration test requested by the administrator.",
                            canSend = {
                                com.coblax.examlock.AdminAuthSession.hasActiveToken() && BuildConfig.REMOTE_DIAGNOSTICS_ENABLED && UserAgeSession.allowsExternalServices &&
                                    revision == TelegramDiagnosticsConsentStore.currentRevision &&
                                    store.read().credentials.let { it?.token == credentials.token && it.chatId == credentials.chatId }
                            }
                        )
                    }
                    feedback = if (result.isSuccess) TelegramConfigurationFeedback.TestSent else TelegramConfigurationFeedback.Failed
                    busy = false
                }
            },
            enabled = !busy && !dirty && destination?.credentials != null &&
                BuildConfig.REMOTE_DIAGNOSTICS_ENABLED && UserAgeSession.allowsExternalServices,
            modifier = actionModifier,
            shape = actionShape
        ) { Text(tr("Send test message", "Uji kirim"), style = AppTextStyles.button) }
        TextButton(
            onClick = {
                if (!com.coblax.examlock.AdminAuthSession.hasActiveToken()) {
                    feedback = TelegramConfigurationFeedback.Expired
                    return@TextButton
                }
                busy = true
                scope.launch {
                    val result = withContext(Dispatchers.IO) { runCatching {
                        check(com.coblax.examlock.AdminAuthSession.hasActiveToken())
                        store.restoreDefault()
                        store.read()
                    } }
                    result.onSuccess(::acceptLoaded)
                    feedback = if (result.isSuccess) TelegramConfigurationFeedback.Restored else TelegramConfigurationFeedback.Failed
                    busy = false
                }
            },
            enabled = !busy && destination != null && destination?.source != TelegramDestinationSource.Default,
            modifier = actionModifier,
            shape = actionShape
        ) { Text(tr("Restore bundled configuration", "Kembali ke bawaan"), style = AppTextStyles.button) }
        feedback?.let {
            Text(when (it) {
                TelegramConfigurationFeedback.Expired -> tr("Reopen Secret Admin and sign in again.", "Buka kembali Secret Admin dan masuk ulang.")
                TelegramConfigurationFeedback.Saved -> tr("Configuration saved securely on this phone.", "Konfigurasi disimpan terenkripsi di HP ini.")
                TelegramConfigurationFeedback.Restored -> tr("Bundled configuration restored.", "Konfigurasi bawaan dipulihkan.")
                TelegramConfigurationFeedback.TestSent -> tr("Test message sent.", "Pesan uji terkirim.")
                TelegramConfigurationFeedback.Failed -> tr("The action failed. Check the configuration and connection, then retry.", "Tindakan gagal. Periksa konfigurasi dan koneksi, lalu coba lagi.")
            }, textAlign = TextAlign.Justify, modifier = Modifier.fillMaxWidth(), style = AppTextStyles.bodyCompact)
        }
    }
}

private enum class TelegramConfigurationFeedback { Saved, Restored, TestSent, Failed, Expired }
