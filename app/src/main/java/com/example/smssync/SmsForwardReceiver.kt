package com.example.smssync
import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Telephony
import android.telephony.SmsManager
import androidx.core.app.NotificationCompat
import org.json.JSONArray
import org.json.JSONObject
class SmsForwardReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.example.smssync.ACTION_SMS_SENT") {
            if (resultCode != Activity.RESULT_OK) notifyAlert(context, "SMS Failed", "Check signal or credit")
            return
        }
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        val prefs = context.getSharedPreferences("sms_cfg", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("enabled", false)) return
        val target = prefs.getString("target_phone", "")?.trim().orEmpty()
        val keyword = prefs.getString("keyword", "")?.trim().orEmpty()
        val key = prefs.getString("secret_key", "default_key").orEmpty()
        if (target.isEmpty()) return
        for (m in Telephony.Sms.Intents.getMessagesFromIntent(intent)) {
            val sender = m.originatingAddress?.trim().orEmpty()
            val body = m.messageBody.orEmpty()
            val matched = keyword.isEmpty() || sender.contains(keyword, true) || body.contains(keyword, true)
            if (!matched) continue
            if (body.contains("???", true) || body.contains("otp", true)) continue
            enqueueAndFlush(context, target, CryptoBox.encrypt("[$sender] $body", key))
        }
    }
    private fun enqueueAndFlush(context: Context, target: String, payload: String) {
        val qPrefs = context.getSharedPreferences("sms_queue", Context.MODE_PRIVATE)
        val arr = JSONArray(qPrefs.getString("queue", "[]"))
        arr.put(JSONObject().put("target", target).put("payload", payload))
        qPrefs.edit().putString("queue", arr.toString()).apply()
        val sms = context.getSystemService(SmsManager::class.java)
        val rem = JSONArray()
        for (i in 0 until arr.length()) {
            val item = arr.getJSONObject(i)
            val parts = sms.divideMessage(item.getString("payload"))
            val intents = ArrayList<PendingIntent>(parts.size)
            for (p in parts.indices) {
                val pi = PendingIntent.getBroadcast(context, (i * 31 + p), Intent("com.example.smssync.ACTION_SMS_SENT").setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
                intents.add(pi)
            }
            try { sms.sendMultipartTextMessage(item.getString("target"), null, parts, intents, null) } catch (_: Exception) { rem.put(item) }
        }
        qPrefs.edit().putString("queue", rem.toString()).apply()
    }
    private fun notifyAlert(context: Context, title: String, text: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) nm.createNotificationChannel(NotificationChannel("sms_sync", "SMS Sync", NotificationManager.IMPORTANCE_HIGH))
        nm.notify(1001, NotificationCompat.Builder(context, "sms_sync").setSmallIcon(android.R.drawable.stat_notify_error).setContentTitle(title).setContentText(text).setAutoCancel(true).build())
    }
}
