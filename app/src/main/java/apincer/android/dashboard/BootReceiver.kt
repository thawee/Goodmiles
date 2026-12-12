package apincer.android.dashboard

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** The head unit fully restarts at every ignition, so the strip returns on boot without opening the app. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) DashboardService.start(context)
    }
}
