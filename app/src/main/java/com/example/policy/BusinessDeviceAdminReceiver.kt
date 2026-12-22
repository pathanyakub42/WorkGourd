package com.example.policy

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

/**
 * Standard Android Enterprise DeviceAdminReceiver for legitimate company-owned devices.
 * Policy controls (suspending restricted apps, lock task mode) only become active when an
 * IT administrator explicitly provisions the device as a Device Owner.
 */
class BusinessDeviceAdminReceiver : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
    }
}
