package com.livetv.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

import com.livetv.Store
import com.livetv.ui.MainActivity

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        val action = intent.action ?: return
        if (Intent.ACTION_BOOT_COMPLETED != action &&
            "android.intent.action.QUICKBOOT_POWERON" != action &&
            "com.htc.intent.action.QUICKBOOT_POWERON" != action
        ) {
            return
        }
        if (!Store.autoStart(context)) return
        if (Store.sources(context).isEmpty()) return
        try {
            val launch = Intent(context, MainActivity::class.java)
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            context.startActivity(launch)
        } catch (_: Exception) {
        }
    }
}
