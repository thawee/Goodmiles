package apincer.android.dashboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The head unit fully restarts at every ignition, so the strip returns on boot, and after an app update, without opening the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) DashboardService.start(context)
    }
}
