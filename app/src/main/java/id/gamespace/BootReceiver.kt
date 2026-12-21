package id.gamespace

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        val a = i.action
        if ((a == Intent.ACTION_BOOT_COMPLETED || a == Intent.ACTION_MY_PACKAGE_REPLACED ||
                a == "android.intent.action.LOCKED_BOOT_COMPLETED") && Prefs.enabled(c)
        ) {
            try { GameMonitorService.start(c) } catch (e: Exception) { }
        }
    }
}
