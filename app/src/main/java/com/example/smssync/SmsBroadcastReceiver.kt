package com.example.smssync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony

class SmsBroadcastReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null || intent == null) return
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        // تجمیع تکه‌های یک پیامک طولانی از یک فرستنده به یک متن کامل
        val grouped = LinkedHashMap<String, StringBuilder>()
        var lastTime = System.currentTimeMillis()
        for (sms in messages) {
            val sender = sms.displayOriginatingAddress ?: sms.originatingAddress ?: "ناشناس"
            val body = sms.displayMessageBody ?: sms.messageBody ?: ""
            if (sms.timestampMillis > 0) lastTime = sms.timestampMillis
            val sb = grouped.getOrPut(sender) { StringBuilder() }
            sb.append(body)
        }

        for ((sender, sb) in grouped) {
            SmsForwardEngine.processIncomingSms(
                context = context.applicationContext,
                rawSender = sender,
                rawBody = sb.toString(),
                timestamp = lastTime,
                source = "SMS"
            )
        }
    }
}