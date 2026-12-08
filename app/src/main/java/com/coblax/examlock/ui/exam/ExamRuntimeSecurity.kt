package com.coblax.examlock.ui.exam

import com.coblax.examlock.AlarmAcknowledgePayload
import com.coblax.examlock.AlarmAcknowledgeType
import com.coblax.examlock.format.diagnosticSectionEventCodes
import com.coblax.examlock.model.DiagnosticEvent
import com.coblax.examlock.model.DiagnosticSection

internal fun alarmDiagnosticSection(type: AlarmAcknowledgeType): DiagnosticSection {
    return when (type) {
        AlarmAcknowledgeType.AppSwitch -> DiagnosticSection.AppSwitch
        AlarmAcknowledgeType.Keyboard -> DiagnosticSection.Keyboard
        AlarmAcknowledgeType.Overlay -> DiagnosticSection.Overlay
        AlarmAcknowledgeType.Bluetooth -> DiagnosticSection.Bluetooth
        AlarmAcknowledgeType.Clipboard -> DiagnosticSection.Clipboard
        AlarmAcknowledgeType.Geofence -> DiagnosticSection.Geofence
        AlarmAcknowledgeType.FakeLocation -> DiagnosticSection.FakeLocation
    }
}

internal fun latestAlarmDetailRef(
    diagnosticEvents: List<DiagnosticEvent>,
    type: AlarmAcknowledgeType
): String {
    val latestEventCode = diagnosticEvents
        .firstOrNull { it.code in diagnosticSectionEventCodes(alarmDiagnosticSection(type)) }
        ?.code
        .orEmpty()
        .ifBlank { "-" }
    return "${type.wireName}:$latestEventCode"
}

internal fun buildAlarmAckEventDetails(
    payload: AlarmAcknowledgePayload,
    result: String
): String {
    return buildString {
        append("alarm_type=").append(payload.alarmType.wireName)
        append(" | detail_ref=").append(payload.detailRef)
        payload.lastTrigger?.let { append(" | trigger=").append(it) }
        payload.appSwitchPinningAtDetection?.let { append(" | lock_task=").append(it) }
        append(" | result=").append(result)
    }
}
