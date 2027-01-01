package com.example.smssync

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlin.concurrent.thread

class SmsNotifListenerService : NotificationListenerService() {

    private val allowedKeywords = listOf(
        "messaging", "mms", "sms",
        "bmelat", "mellat", "blu", "saman", "melli", "sadad", "tejarat",
        "saderat", "pasargad", "sepah", "wepod", "parsian", "keshavarzi",
        "refah", "resalat", "ayandeh", "shahr", "bank", "baam", "hamrahbank"
    )

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName?.lowercase() ?: return
        if (pkg == packageName.lowercase()) return
        if (allowedKeywords.none { pkg.contains(it) }) return

        val extras = sbn.notification?.extras ?: return
        var sender = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        var body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()

        // استخراج آخرین پیام در حالت MessagingStyle (گوگل مسیجز)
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

        // استخراج آخرین خط در حالت گروه‌بندی اعلان‌ها (InboxStyle)
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (!textLines.isNullOrEmpty()) {
            val lastLine = textLines.lastOrNull()?.toString().orEmpty().trim()
            if (lastLine.isNotBlank() && (body.isBlank() || body.contains("پیام جدید") || body.contains("new messages", true))) {
                body = lastLine
            }
        }

        if (body.isBlank()) return
        val appCtx = applicationContext
        val finalSender = sender.ifBlank { pkg }
        val finalBody = body
        val postTime = sbn.postTime
        val srcTag = if (pkg.contains("messaging") || pkg.contains("mms") || pkg.contains("sms")) "NOTIF" else "BANK_APP"

        thread {
            SmsForwardEngine.processIncomingSms(
                context = appCtx,
                rawSender = finalSender,
                rawBody = finalBody,
                timestamp = postTime,
                source = srcTag
            )
        }
    }
}