package com.dailio.app

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.dailio.app.data.FinanceDatabase
import com.dailio.app.data.LedgerStore
import com.dailio.app.data.TaskStore
import com.dailio.core.NotificationPlan
import java.time.LocalDate
import java.util.Calendar

/** Once a day (inexact, no special alarm permission) the app checks what is due and shows it once. Never saves or changes money data. */
object Reminders {
    private const val CHANNEL = "dailio_reminders"

    fun schedule(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 9); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            if (timeInMillis < System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        am.setInexactRepeating(AlarmManager.RTC, at.timeInMillis, AlarmManager.INTERVAL_DAY, pending(context))
    }

    fun cancel(context: Context) = (context.getSystemService(Context.ALARM_SERVICE) as AlarmManager).cancel(pending(context))

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 1, Intent(context, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    /** Returns how many notifications were shown. If notifications are not allowed nothing is marked as sent. */
    fun runNow(context: Context, today: LocalDate = LocalDate.now()): Int {
        if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission("android.permission.POST_NOTIFICATIONS") != PackageManager.PERMISSION_GRANTED) return 0
        val helper = FinanceDatabase(context)
        try {
            val tasks = TaskStore(helper)
            val due = NotificationPlan.due(today, tasks.tasks(), LedgerStore(helper).darets(), emptyList(), tasks.sentKeys(), LedgerStore(helper).profile().currency)
            if (due.isEmpty()) return 0
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Dailio", NotificationManager.IMPORTANCE_DEFAULT))
            due.forEach { r ->
                val n = Notification.Builder(context, CHANNEL).setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(r.title).setContentText(r.body).setAutoCancel(true).build()
                nm.notify(r.key.hashCode(), n)
                tasks.markSent(r.key, today)
            }
            return due.size
        } finally { helper.close() }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) { Reminders.runNow(context) }
}

/** Alarms are lost after a restart: set the daily check again. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) Reminders.schedule(context)
    }
}
