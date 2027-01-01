package com.example.smssync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import kotlin.concurrent.thread

class SmsBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val grouped = LinkedHashMap<String, StringBuilder>()
        var lastTime = System.currentTimeMillis()
        for (sms in messages) {
            val sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: "ناشناس"
            val body = sms.displayMessageBody ?: sms.messageBody ?: ""
            if (sms.timestampMillis > 0) lastTime = sms.timestampMillis
            grouped.getOrPut(sender) { StringBuilder() }.append(body)
        }

        val appCtx = context.applicationContext
        val pending = goAsync()
        thread {
            try {
                for ((sender, sb) in grouped) {
                    SmsForwardEngine.processIncomingSms(
                        context = appCtx,
                        rawSender = sender,
                        rawBody = sb.toString(),
                        timestamp = lastTime,
                        source = "SMS"
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }
}