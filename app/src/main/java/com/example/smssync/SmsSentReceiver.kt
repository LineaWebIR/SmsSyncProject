package com.example.smssync

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.SmsManager

class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (context == null) return
        val label = intent?.getStringExtra("label").orEmpty().ifBlank { "SMS" }
        val status = when (resultCode) {
            Activity.RESULT_OK -> "تحویل به شبکه موفق"
            SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "رد شد (محدودیت HyperOS یا خطای سیم‌کارت)"
            SmsManager.RESULT_ERROR_NO_SERVICE -> "خطا: بدون آنتن"
            SmsManager.RESULT_ERROR_RADIO_OFF -> "خطا: حالت پرواز"
            SmsManager.RESULT_ERROR_NULL_PDU -> "خطا: PDU نامعتبر"
            else -> "خطای شبکه (کد $resultCode)"
        }
        SmsForwardEngine.logSentResult(context.applicationContext, "$label -> $status")
    }
}