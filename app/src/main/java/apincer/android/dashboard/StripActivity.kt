package apincer.android.dashboard

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings

/**
 * Starts the strip without covering the screen, for a launcher's Goodmiles card. When the strip already shows, or may not
 * be drawn, the full app opens instead, so a tap always does something.
 */
class StripActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val hiddenOverLauncher = Dashboard.hideOverLauncher.value && Dashboard.launcherInFront.value
        if (!hiddenOverLauncher && opensStrip(Dashboard.stripShown, Settings.canDrawOverlays(this))) {
            DashboardService.start(this)
        } else {
            startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
        }
        // Theme.NoDisplay requires this before onResume.
        finish()
    }
}

fun opensStrip(shown: Boolean, allowed: Boolean) = allowed && !shown
