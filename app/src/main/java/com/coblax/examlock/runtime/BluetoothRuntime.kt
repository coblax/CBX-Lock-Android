package com.coblax.examlock.runtime

import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings


internal fun requiresBluetoothExamPermission(): Boolean = false

internal fun hasBluetoothExamPermission(context: Context): Boolean {
    return readBluetoothEnabledSetting(context) != null
}

internal fun readBluetoothEnabledSetting(context: Context): Int? {
    val manager = context.packageManager
    if (!manager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH) &&
        !manager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
    ) return 0
    return runCatching {
        Settings.Global.getInt(context.contentResolver, Settings.Global.BLUETOOTH_ON)
    }.getOrNull()
}

/** Only a confirmed OFF state is safe; inaccessible or invalid settings fail closed. */
internal fun bluetoothSettingBlocksExam(setting: Int?): Boolean = setting != 0

internal fun isBluetoothEnabledForExam(context: Context): Boolean =
    bluetoothSettingBlocksExam(readBluetoothEnabledSetting(context))

internal fun getBluetoothAdapterStateLabel(context: Context): String =
    when (readBluetoothEnabledSetting(context)) {
        0 -> "OFF"
        1 -> "ON"
        else -> "UNKNOWN"
    }

internal fun getBluetoothConnectedDevicesCount(context: Context): Int? {
    // OFF implies no Bluetooth connections. Active-device inventories require extra access.
    return if (readBluetoothEnabledSetting(context) == 0) 0 else null
}

internal fun isBluetoothA2dpOrHeadsetConnected(context: Context): Boolean? {
    return if (readBluetoothEnabledSetting(context) == 0) false else null
}
