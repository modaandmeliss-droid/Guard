package app.guard

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent

class GuardAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        Policy(context).finishProvisioning()
    }
}
