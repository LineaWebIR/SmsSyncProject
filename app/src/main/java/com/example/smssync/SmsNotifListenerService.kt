package com.example.smssync

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty().trim()
        val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().trim()
        if (title.isBlank() && text.isBlank()) return

        val prefs = getSharedPreferences("pulsesync_cache", MODE_PRIVATE)

        // جلوگیری از ثبت و ارسال تکراری روی اعلان یکسان
        val dedupKey = "$title|$text|${sbn.postTime / 12000L}"
        if (dedupKey == prefs.getString("last_notif_key", "")) return
        prefs.edit().putString("last_notif_key", dedupKey).apply()

        // ذخیره پیام جدید در کش
        val raw = prefs.getString("items_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        arr.put(JSONObject().apply {
            put("id", sbn.postTime)
            put("address", title.ifBlank { pkg })
            put("body", text)
            put("date", sbn.postTime)
        })
        val trimmed = JSONArray()
        val start = if (arr.length() > 250) arr.length() - 250 else 0
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        prefs.edit().putString("items_json", trimmed.toString()).apply()

        // اطلاع‌رسانی زنده به UI اگر صفحه باز باشد
        sendBroadcast(Intent("com.example.smssync.NEW_SMS_CACHED").setPackage(packageName))

        // بررسی شرایط ارسال خودکار
        val autoEnabled = prefs.getBoolean("auto_forward_enabled", false)
        val forwardAll = prefs.getBoolean("forward_all_enabled", false)
        val targetPhone = prefs.getString("target_phone", "").orEmpty().replace("\\s+".toRegex(), "")
        if (!autoEnabled || targetPhone.isBlank()) return

        var matched = forwardAll
        if (!matched) {
            val rulesRaw = prefs.getString("match_rules_json", "[]") ?: "[]"
            val rules = try { JSONArray(rulesRaw) } catch (_: Exception) { JSONArray() }
            val combined = "$title $text"
            for (i in 0 until rules.length()) {
                val rule = rules.optString(i, "").trim()
                if (rule.isNotBlank() && combined.contains(rule, ignoreCase = true)) {
                    matched = true
                    break
                }
            }
        }
        if (!matched) return

        sendSmsDirect(targetPhone, "[$title] $text")
    }

    private fun sendSmsDirect(dest: String, message: String) {
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            Log.e("SmsNotifListener", "SEND_SMS permission not granted")
            return
        }
        try {
            val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                getSystemService(SmsManager::class.java) ?: return
            } else {
                @Suppress("DEPRECATION")
                SmsManager.getDefault()
            }
            val cleanText = message.take(900)
            val parts = smsManager.divideMessage(cleanText)
            val sentIntents = ArrayList<PendingIntent>(parts.size)
            for (i in parts.indices) {
                val intent = Intent("com.example.smssync.SENT_ACTION").setPackage(packageName)
                intent.data = Uri.parse("sms://$dest/$i")
                sentIntents.add(
                    PendingIntent.getBroadcast(
                        this,
                        ((System.currentTimeMillis() + i) % Int.MAX_VALUE).toInt(),
                        intent,
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                )
            }
            smsManager.sendMultipartTextMessage(dest, null, parts, sentIntents, null)
            Log.d("SmsNotifListener", "Auto-forwarded SMS to $dest (${parts.size} parts)")
        } catch (e: Exception) {
            Log.e("SmsNotifListener", "Auto-forward failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }
}