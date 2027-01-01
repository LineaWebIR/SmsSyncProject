package com.example.smssync

import android.Manifest
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class SmsItem(
    val id: Long,
    val address: String,
    val body: String,
    val date: Long
)

data class PresetGroup(
    val key: String,
    val title: String,
    val subtitle: String,
    val iconRes: Int,
    val accentHex: String,
    val keywords: List<String>
)

object SmsForwardEngine {

    const val PREFS_NAME = "pulsesync_cache"
    const val ACTION_NEW_SMS = "com.example.smssync.NEW_SMS_CACHED"
    const val ACTION_SMS_SENT = "com.example.smssync.SENT_ACTION"

    private val negativeAmountRegex = Regex("(?<!\\d)-[\\d,،]+|[\\d,،]+-(?!\\d)")

    val presetGroups: List<PresetGroup> by lazy {
        listOf(
            PresetGroup(
                key = "grp_withdraw",
                title = "برداشت و تراکنش بانکی",
                subtitle = "برداشت، خرید، انتقال، کسر، پرداخت، مبلغ منفی، مانده و پوز",
                iconRes = R.drawable.ic_wallet,
                accentHex = "#F43F5E",
                keywords = listOf(
                    "برداشت", "برداشتی", "برداشت وجه", "کسر", "کاهش", "خرید", "پرداخت",
                    "انتقال", "حواله", "کارت به کارت", "خروج", "مانده", "موجودی",
                    "تراکنش", "مبلغ", "پوز", "کارتخوان", "خودپرداز", "شاپرک", "ساتنا",
                    "پایا", "شبا", "پل", "قسط", "قبض", "شارژ", "بدهکار", "بدهی",
                    "کارت", "حساب", "ریال", "تومان", "withdraw", "debit", "purchase", "transfer"
                )
            ),
            PresetGroup(
                key = "grp_otp",
                title = "رمز پویا و کد تایید",
                subtitle = "رمز دوم، یک‌بار مصرف، کد امنیتی، کد ورود و OTP",
                iconRes = R.drawable.ic_key,
                accentHex = "#F59E0B",
                keywords = listOf(
                    "رمز", "پویا", "دوم", "یکبار مصرف", "یک بار مصرف", "کد تایید",
                    "کد ورود", "کد امنیتی", "کد فعال", "محرمانه", "احراز", "تایید",
                    "otp", "code", "pass", "pin", "cvv", "verify", "verification", "dynamic"
                )
            ),
            PresetGroup(
                key = "grp_deposit",
                title = "واریز و دریافت وجه",
                subtitle = "واریز به حساب، سود، حقوق، برگشت وجه و بستانکار",
                iconRes = R.drawable.ic_arrow_down,
                accentHex = "#10B981",
                keywords = listOf(
                    "واریز", "افزایش", "دریافت", "برگشت وجه", "سود", "حقوق", "بستانکار",
                    "deposit", "credit"
                )
            ),
            PresetGroup(
                key = "grp_banks",
                title = "همه پیامک‌های بانکی",
                subtitle = "ملت، ملی، سامان، بلو، صادرات، تجارت، سپه، پاسارگاد و سرشماره‌ها",
                iconRes = R.drawable.ic_bank,
                accentHex = "#38BDF8",
                keywords = listOf(
                    "بانک", "ملت", "ملی", "صادرات", "تجارت", "سپه", "پاسارگاد", "سامان",
                    "پارسیان", "کشاورزی", "رفاه", "رسالت", "مهر ایران", "شهر", "آینده",
                    "گردشگری", "اقتصاد نوین", "سینا", "کارآفرین", "بلو", "ویپاد", "بانک دی",
                    "bank", "mellat", "melli", "saman", "blu", "pasargad", "tejarat",
                    "saderat", "sepah", "keshavarzi", "refah", "shahr", "ayandeh",
                    "resalat", "mehr", "parsian", "wepod", "983000", "982000", "3000", "2000"
                )
            ),
            PresetGroup(
                key = "grp_all",
                title = "همه پیامک‌های ورودی",
                subtitle = "ارسال خودکار تمام پیامک‌ها بدون هیچ فیلتری",
                iconRes = R.drawable.ic_bolt,
                accentHex = "#6366F1",
                keywords = emptyList()
            )
        )
    }

    fun normalizeFa(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '\u064A', '\u0649' -> sb.append('\u06CC')
                '\u0643' -> sb.append('\u06A9')
                '\u0629' -> sb.append('\u0647')
                '\u0623', '\u0625', '\u0622' -> sb.append('\u0627')
                '\u200C', '\u200F', '\u200E' -> sb.append(' ')
                '\u0640' -> {}
                in '\u06F0'..'\u06F9' -> sb.append(('0'.code + (ch.code - 0x06F0)).toChar())
                in '\u0660'..'\u0669' -> sb.append(('0'.code + (ch.code - 0x0660)).toChar())
                else -> sb.append(ch)
            }
        }
        return sb.toString().lowercase(Locale.ROOT).replace("\\s+".toRegex(), " ").trim()
    }

    fun isGroupEnabled(context: Context, key: String): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.contains("groups_initialized")) {
            prefs.edit()
                .putBoolean("groups_initialized", true)
                .putBoolean("grp_withdraw", true)
                .putBoolean("grp_otp", true)
                .apply()
        }
        return prefs.getBoolean(key, false)
    }

    fun setGroupEnabled(context: Context, key: String, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("groups_initialized", true)
            .putBoolean(key, enabled)
            .apply()
    }

    fun getSelectedSenders(context: Context): MutableSet<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("selected_senders_json", "[]") ?: "[]"
        val out = linkedSetOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotBlank()) out.add(s)
            }
        } catch (_: Exception) {}
        return out
    }

    fun saveSelectedSenders(context: Context, senders: Collection<String>) {
        val arr = JSONArray()
        senders.map { it.trim() }.filter { it.isNotBlank() }.distinct().forEach { arr.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString("selected_senders_json", arr.toString()).apply()
    }

    fun toggleSender(context: Context, sender: String): Boolean {
        val current = getSelectedSenders(context)
        val normTarget = normalizeFa(sender)
        val existing = current.firstOrNull { normalizeFa(it) == normTarget }
        val added = if (existing != null) {
            current.remove(existing)
            false
        } else {
            current.add(sender.trim())
            true
        }
        saveSelectedSenders(context, current)
        return added
    }

    fun addSenders(context: Context, senders: Collection<String>) {
        val current = getSelectedSenders(context)
        val existingNorm = current.map { normalizeFa(it) }.toMutableSet()
        for (s in senders) {
            val clean = s.trim()
            val n = normalizeFa(clean)
            if (clean.isNotBlank() && n !in existingNorm) {
                current.add(clean)
                existingNorm.add(n)
            }
        }
        saveSelectedSenders(context, current)
    }

    fun getForwardLogs(context: Context): List<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("forward_log_json", "[]") ?: "[]"
        val list = mutableListOf<String>()
        try {
            val arr = JSONArray(raw)
            for (i in arr.length() - 1 downTo 0) {
                list.add(arr.optString(i, ""))
            }
        } catch (_: Exception) {}
        return list
    }

    fun logSentResult(context: Context, entry: String) {
        appendLog(context, entry)
        context.sendBroadcast(Intent(ACTION_NEW_SMS).setPackage(context.packageName))
    }

    private fun appendLog(context: Context, entry: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString("forward_log_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
        arr.put(entry)
        val trimmed = JSONArray()
        val start = if (arr.length() > 30) arr.length() - 30 else 0
        for (i in start until arr.length()) trimmed.put(arr.get(i))
        prefs.edit().putString("forward_log_json", trimmed.toString()).apply()
    }

    @Synchronized
    fun processIncomingSms(
        context: Context,
        rawSender: String,
        rawBody: String,
        timestamp: Long,
        source: String
    ) {
        val sender = rawSender.trim().ifBlank { "ناشناس" }
        val body = rawBody.trim()
        if (body.isBlank()) return

        val normBody = normalizeFa(body)
        if (source == "NOTIF" && (
                normBody.contains("sensitive notification") ||
                normBody.contains("محتوای اعلان حساس") ||
                normBody.contains("hidden") ||
                normBody == "پیام جدید" ||
                normBody.matches(Regex("^\\d+ پیام جدید$"))
            )
        ) {
            return
        }

        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // جلوگیری از ارسال تکراری در بازه ۲۵ ثانیه
        val bucket = timestamp / 25000L
        val sig = "${normalizeFa(sender)}|${normBody.take(90)}|$bucket"
        val recentRaw = prefs.getString("recent_sigs_json", "[]") ?: "[]"
        val recentArr = try { JSONArray(recentRaw) } catch (_: Exception) { JSONArray() }
        for (i in 0 until recentArr.length()) {
            if (recentArr.optString(i) == sig) return
        }
        recentArr.put(sig)
        val nextRecent = JSONArray()
        val rStart = if (recentArr.length() > 25) recentArr.length() - 25 else 0
        for (i in rStart until recentArr.length()) nextRecent.put(recentArr.get(i))
        prefs.edit().putString("recent_sigs_json", nextRecent.toString()).apply()

        // ذخیره پیام در کش صندوق
        val rawItems = prefs.getString("items_json", "[]") ?: "[]"
        val itemsArr = try { JSONArray(rawItems) } catch (_: Exception) { JSONArray() }
        itemsArr.put(JSONObject().apply {
            put("id", timestamp)
            put("address", sender)
            put("body", body)
            put("date", timestamp)
        })
        val trimmedItems = JSONArray()
        val iStart = if (itemsArr.length() > 300) itemsArr.length() - 300 else 0
        for (i in iStart until itemsArr.length()) trimmedItems.put(itemsArr.get(i))
        prefs.edit().putString("items_json", trimmedItems.toString()).apply()

        context.sendBroadcast(Intent(ACTION_NEW_SMS).setPackage(context.packageName))

        val autoEnabled = prefs.getBoolean("auto_forward_enabled", false)
        val targetPhone = prefs.getString("target_phone", "").orEmpty().replace("\\s+".toRegex(), "")
        if (!autoEnabled || targetPhone.isBlank()) return

        val matchedReason = findMatchingReason(context, sender, body)
        if (matchedReason == null) {
            appendLog(context, "$sender • تطابق نداشت ($source): ${body.take(36)}")
            context.sendBroadcast(Intent(ACTION_NEW_SMS).setPackage(context.packageName))
            return
        }

        val result = sendSms(context, targetPhone, "[$sender] $body")
        val statusLabel = if (result.first) result.second else "خطا: ${result.second}"
        appendLog(context, "$sender • $matchedReason • $statusLabel ($source)")
        context.sendBroadcast(Intent(ACTION_NEW_SMS).setPackage(context.packageName))
    }

    private fun findMatchingReason(context: Context, sender: String, body: String): String? {
        if (isGroupEnabled(context, "grp_all")) return "همه پیامک‌ها"

        val normSender = normalizeFa(sender)
        val normCombined = normalizeFa("$sender $body")

        val chosenSenders = getSelectedSenders(context)
        for (s in chosenSenders) {
            val ns = normalizeFa(s)
            if (ns.isNotBlank() && (normSender == ns || normSender.contains(ns) || ns.contains(normSender))) {
                return "فرستنده: $s"
            }
        }

        if (isGroupEnabled(context, "grp_withdraw") && negativeAmountRegex.containsMatchIn(normCombined)) {
            return "برداشت (مبلغ منفی)"
        }

        for (g in presetGroups) {
            if (g.key == "grp_all") continue
            if (!isGroupEnabled(context, g.key)) continue
            for (kw in g.keywords) {
                val nkw = normalizeFa(kw)
                if (nkw.isNotBlank() && normCombined.contains(nkw)) {
                    return g.title
                }
            }
        }

        return null
    }

    fun sendSms(context: Context, dest: String, message: String): Pair<Boolean, String> {
        val cleanDest = dest.replace("\\s+".toRegex(), "")
        if (cleanDest.isBlank()) return false to "شماره مقصد خالی است"
        if (context.checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            return false to "مجوز SEND_SMS فعال نیست"
        }
        return try {
            val smsManager = resolveSmsManager(context)
                ?: return false to "سرویس پیامک در دسترس نیست"

            // فشرده‌سازی خطوط خالی تا پیامک بانکی تا حد ممکن کوتاه شود
            val compact = message
                .replace("[\\r\\n]+".toRegex(), " ")
                .replace("\\s+".toRegex(), " ")
                .trim()
                .take(260)

            // ارسال با sendTextMessage به‌جای sendMultipartTextMessage برای دور زدن باگ HyperOS روی پیام‌های چندتکه
            val chunks = splitSafeChunks(compact, 64)
            for (i in chunks.indices) {
                val partText = if (chunks.size == 1) chunks[i] else "${i + 1}/${chunks.size} ${chunks[i]}"
                val label = "تکه ${i + 1}/${chunks.size}"
                val pi = buildSentPendingIntent(context, cleanDest, i, label)
                smsManager.sendTextMessage(cleanDest, null, partText, pi, null)
                if (i < chunks.lastIndex) {
                    try { Thread.sleep(1100L) } catch (_: InterruptedException) {}
                }
            }
            Log.d("SmsForwardEngine", "Sent ${chunks.size} single-part SMS to $cleanDest")
            true to "ارسال شد (${chunks.size} بخش)"
        } catch (e: Exception) {
            Log.e("SmsForwardEngine", "Send failed: ${e.javaClass.simpleName}: ${e.message}")
            false to "${e.javaClass.simpleName}: ${e.message ?: "خطای نامشخص"}"
        }
    }

    private fun splitSafeChunks(text: String, maxLen: Int): List<String> {
        if (text.length <= 68) return listOf(text)
        val chunks = mutableListOf<String>()
        var idx = 0
        while (idx < text.length && chunks.size < 4) {
            val end = (idx + maxLen).coerceAtMost(text.length)
            chunks.add(text.substring(idx, end).trim())
            idx = end
        }
        return chunks.filter { it.isNotBlank() }
    }

    private fun resolveSmsManager(context: Context): SmsManager? {
        val defaultSubId = SmsManager.getDefaultSmsSubscriptionId()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java) ?: return null
            if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                base.createForSubscriptionId(defaultSubId)
            } else {
                base
            }
        } else {
            @Suppress("DEPRECATION")
            if (defaultSubId != SubscriptionManager.INVALID_SUBSCRIPTION_ID) {
                SmsManager.getSmsManagerForSubscriptionId(defaultSubId)
            } else {
                SmsManager.getDefault()
            }
        }
    }

    private fun buildSentPendingIntent(context: Context, dest: String, index: Int, label: String): PendingIntent {
        val intent = Intent(ACTION_SMS_SENT).setPackage(context.packageName)
        intent.data = Uri.parse("sms://$dest/$index/${System.nanoTime()}")
        intent.putExtra("label", label)
        return PendingIntent.getBroadcast(
            context,
            ((System.currentTimeMillis() + index) % Int.MAX_VALUE).toInt(),
            intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
    }
}