package com.phoneuse.app

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import com.phoneuse.i18n.tr
import com.phoneuse.notify.Notifier

/**
 * Keeps a user-started FENRIR agent session visible and running while the user switches apps.
 * The persistent notification owns the live controls (reply, voice steering and stop).
 *
 * This does not make Android promise that a process can never be killed; it gives the user-visible run the
 * appropriate foreground priority and a clear, actionable notification. The service is deliberately not sticky:
 * a killed process must not silently restart and repeat phone actions.
 */
class AgentForegroundService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val conversationId = intent?.getLongExtra(EXTRA_CONVERSATION, -1L)?.takeIf { it >= 0 }
        val title = intent?.getStringExtra(EXTRA_TITLE)?.takeIf { it.isNotBlank() }
            ?: tr("FENRIR agent session", "FENRIR agent oturumu")
        val notification = Notifier.progressNotification(
            this,
            conversationId,
            title,
            tr("Starting…", "Başlatılıyor…"),
            0,
            System.currentTimeMillis(),
        )
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            Log.e(TAG, "could not enter foreground", e)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    companion object {
        const val NOTIFICATION_ID = Notifier.PROGRESS_NOTIFICATION_ID
        const val EXTRA_CONVERSATION = "com.phoneuse.agent.EXTRA_CONVERSATION"
        const val EXTRA_TITLE = "com.phoneuse.agent.EXTRA_TITLE"
        private const val TAG = "FenrirAgentService"

        /** Call only when a run was explicitly started by the user, not for unattended routines. */
        fun start(context: Context, conversationId: Long?, title: String) {
            val intent = Intent(context, AgentForegroundService::class.java)
                .putExtra(EXTRA_CONVERSATION, conversationId ?: -1L)
                .putExtra(EXTRA_TITLE, title)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, AgentForegroundService::class.java))
        }
    }
}
