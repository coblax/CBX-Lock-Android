package com.coblax.examlock.persistence

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.coblax.examlock.runtime.TelegramMessageQueueHolder
import com.coblax.examlock.runtime.TelegramPersistentQueue

internal enum class UserAgeGroup {
    Unknown,
    Under13,
    Age13AndOver
}

/** Only an explicitly remembered age group survives the current user session. */
internal object UserAgeSession {
    private const val PreferencesName = "user_age_choice"
    private const val KeyAgeGroup = "remembered_age_group"
    var group by mutableStateOf(UserAgeGroup.Unknown)
        private set

    val allowsExternalServices: Boolean
        get() = group == UserAgeGroup.Age13AndOver

    fun select(context: Context, selected: UserAgeGroup, rememberOnDevice: Boolean = false) {
        require(selected != UserAgeGroup.Unknown)
        reset(context)
        if (rememberOnDevice) {
            context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).edit()
                .putString(KeyAgeGroup, selected.name).apply()
        }
        group = selected
    }

    fun beginSession(context: Context) {
        TelegramDiagnosticsConsentStore.revokeConsent(context)
        TelegramMessageQueueHolder.shutdown()
        group = rememberedGroup(context)
        if (group != UserAgeGroup.Age13AndOver) TelegramPersistentQueue(context).clear()
    }

    fun finishSession(context: Context) = beginSession(context)

    fun reset(context: Context) {
        ExamStallLogStore.forgetRecovery(context)
        group = UserAgeGroup.Unknown
        TelegramDiagnosticsConsentStore.revokeConsent(context)
        TelegramMessageQueueHolder.shutdown()
        context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE).edit()
            .remove(KeyAgeGroup).apply()
        TelegramPersistentQueue(context).clear()
    }

    private fun rememberedGroup(context: Context): UserAgeGroup {
        val saved = context.getSharedPreferences(PreferencesName, Context.MODE_PRIVATE)
            .getString(KeyAgeGroup, null)
        return UserAgeGroup.entries.firstOrNull { it.name == saved } ?: UserAgeGroup.Unknown
    }
}
