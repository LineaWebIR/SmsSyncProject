package com.example.smssync

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

class SmsNotifListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (!pkg.contains("messaging", ignoreCase = true) && !pkg.contains("mms", ignoreCase = true)) return

        val extras = sbn.notification?.extras ?: return
        var sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        var body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()

        // استخراج آخرین پیام از EXTRA_MESSAGES در Google Messages
        @Suppress("DEPRECATION")
        val msgBundles = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (!msgBundles.isNullOrEmpty()) {
            val lastBundle = msgBundles.lastOrNull() as? Bundle
            if (lastBundle != null) {
                val msgText = lastBundle.getCharSequence("text")?.toString().orEmpty().trim()
                val msgSender = lastBundle.getCharSequence("sender")?.toString().orEmpty().trim()
                if (msgText.isNotBlank()) body = msgText
                if (msgSender.isNotBlank() && sender.isBlank()) sender = msgSender
            }
        }

        if (body.isBlank()) return
        SmsForwardEngine.processIncomingSms(
            context = applicationContext,
            rawSender = sender.ifBlank { pkg },
            rawBody = body,
            timestamp = sbn.postTime,
            source = "NOTIF"
        )
    }
}