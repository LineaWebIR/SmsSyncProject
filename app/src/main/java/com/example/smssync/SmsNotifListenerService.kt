package com.example.smssync

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.telephony.SmsManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

class SmsNotifListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val pkg = sbn.packageName ?: return
        if (!pkg.contains("messaging", ignoreCase = true) && !pkg.contains("mms", ignoreCase = true)) return

        val extras = sbn.notification?.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return

        val prefs = getSharedPreferences("pulsesync_cache", MODE_PRIVATE)

        // ذخیره در کش لیست
        val raw = prefs.getString("items_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        val dedupKey = "||"
        val lastKey = prefs.getString("last_notif_key", "")
        if (dedupKey == lastKey) return
        prefs.edit().putString("last_notif_key", dedupKey).apply()

        arr.put(JSONObject().apply {
            put("id", sbn.postTime)
            put("address", title.ifBlank { pkg })
            put("body", text)
            put("date", sbn.postTime)
        })
        val trimmed = JSONArray()
        val start = if (arr.length() > 200) arr.length() - 200 else 0
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        prefs.edit().putString("items_json", trimmed.toString()).apply()

        // بررسی ارسال خودکار
        val autoEnabled = prefs.getBoolean("auto_forward_enabled", false)
        val targetPhone = prefs.getString("target_phone", "").orEmpty().trim()
        val rulesRaw = prefs.getString("match_rules_json", "[]") ?: "[]"
        if (!autoEnabled || targetPhone.isBlank()) return

        val rules = try { JSONArray(rulesRaw) } catch (_: Exception) { JSONArray() }
        if (rules.length() == 0) return

        val combined = " "
        var matched = false
        for (i in 0 until rules.length()) {
            val rule = rules.optString(i, "").trim()
            if (rule.isNotBlank() && combined.contains(rule, ignoreCase = true)) {
                matched = true
                break
            }
        }
        if (!matched) return

        sendSmsDirect(targetPhone, "[] ")
    }

    private fun sendSmsDirect(dest: String, message: String) {
        try {
            val smsManager = getSystemService(SmsManager::class.java) ?: return
            val cleanText = message.take(900)
            val parts = smsManager.divideMessage(cleanText)
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            for (i in parts.indices) {
                val intent = Intent("com.example.smssync.SENT_ACTION").setPackage(packageName)
                intent.data = Uri.parse("sms:///")
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        this,
                        (System.currentTimeMillis() % Int.MAX_VALUE).toInt() + i,
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                )
            }
            smsManager.sendMultipartTextMessage(dest, null, parts, sentIntents, null)
            Log.d("SmsNotifListener", "Auto-forwarded to ")
        } catch (e: Exception) {
            Log.e("SmsNotifListener", "Auto-forward failed: : ")
        }
    }
}
