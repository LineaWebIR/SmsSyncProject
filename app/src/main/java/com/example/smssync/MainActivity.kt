package com.example.smssync

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.provider.Telephony
import android.telephony.SmsManager
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

data class SmsItem(
    val id: Long,
    val address: String,
    val body: String,
    val date: Long
)

class MainActivity : Activity() {

    private val bgDark = Color.parseColor("#0E1117")
    private val surfaceCard = Color.parseColor("#171C26")
    private val surfaceElevated = Color.parseColor("#1F2735")
    private val goldAccent = Color.parseColor("#B79A05")
    private val goldSoft = Color.parseColor("#87782A")
    private val textPrimary = Color.parseColor("#F3F5F8")
    private val textMuted = Color.parseColor("#9AA4B2")
    private val dangerColor = Color.parseColor("#E57373")

    private val permRequestCode = 1001
    private var allMessages = listOf<SmsItem>()
    private var filteredMessages = listOf<SmsItem>()
    private val selectedIds = mutableSetOf<Long>()

    private lateinit var statusText: TextView
    private lateinit var badgeText: TextView
    private lateinit var selectAllBtn: Button
    private lateinit var sendBtn: Button
    private lateinit var searchInput: EditText
    private lateinit var progressBar: ProgressBar
    private lateinit var listView: ListView
    private lateinit var emptyView: TextView
    private lateinit var bottomBar: LinearLayout
    private lateinit var selectedCountText: TextView
    private lateinit var adapter: BaseAdapter
    private val dateFmt = SimpleDateFormat("MM/dd HH:mm", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = surfaceCard
        window.navigationBarColor = bgDark

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bgDark)
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceCard)
            setPadding(dp(16), dp(14), dp(12), dp(14))
        }

        val titleBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

        titleBox.addView(TextView(this).apply {
            text = "PulseSync"
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 21f)
            typeface = Typeface.DEFAULT_BOLD
        })
        statusText = TextView(this).apply {
            text = "آماده برای بارگذاری پیامک‌ها"
            setTextColor(textMuted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        titleBox.addView(statusText)

        topBar.addView(titleBox)
        topBar.addView(makeIconButton("↻", goldAccent) {
            if (hasReadSms()) loadInbox() else requestSmsPermissions()
        })
        topBar.addView(makeIconButton("⚙", textMuted) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            })
        })
        root.addView(topBar)

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(12), dp(14), 0)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }

        val statusCard = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = roundedDrawable(surfaceCard, 14f, goldSoft, 1)
            setPadding(dp(14), dp(10), dp(10), dp(10))
        }
        badgeText = TextView(this).apply {
            text = "بررسی مجوز..."
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        selectAllBtn = Button(this).apply {
            text = "انتخاب همه"
            isAllCaps = false
            setTextColor(goldAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = roundedDrawable(Color.TRANSPARENT, 10f)
            setOnClickListener {
                val allSelected = filteredMessages.isNotEmpty() && filteredMessages.all { it.id in selectedIds }
                if (allSelected) selectedIds.clear() else filteredMessages.forEach { selectedIds.add(it.id) }
                updateSelectionUi()
                adapter.notifyDataSetChanged()
            }
        }
        statusCard.addView(badgeText)
        statusCard.addView(selectAllBtn)
        content.addView(statusCard)
        // تنظیمات ارسال خودکار (شماره مقصد + لیست پیام/شرط + سوییچ)
        val prefs = getSharedPreferences("pulsesync_cache", MODE_PRIVATE)
        val autoCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = roundedDrawable(surfaceCard, 14f, goldSoft, 1)
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
        val phoneRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val phoneInput = EditText(this).apply {
            hint = "شماره مقصد (مثلاً +98912...)"
            setText(prefs.getString("target_phone", ""))
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            background = roundedDrawable(surfaceElevated, 10f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val savePhoneBtn = Button(this).apply {
            text = "ذخیره شماره"
            isAllCaps = false
            setTextColor(Color.parseColor("#141103"))
            background = roundedDrawable(goldAccent, 10f)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.leftMargin = dp(8)
            layoutParams = lp
            setOnClickListener {
                prefs.edit().putString("target_phone", phoneInput.text.toString().trim()).apply()
                Toast.makeText(this@MainActivity, "شماره ذخیره شد", Toast.LENGTH_SHORT).show()
            }
        }
        phoneRow.addView(phoneInput)
        phoneRow.addView(savePhoneBtn)

        val ruleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(8)
            layoutParams = lp
        }
        val ruleInput = EditText(this).apply {
            hint = "افزودن متن/فرستنده به لیست خودکار..."
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            isSingleLine = true
            background = roundedDrawable(surfaceElevated, 10f)
            setPadding(dp(10), dp(8), dp(10), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val addRuleBtn = Button(this).apply {
            text = "+ لیست"
            isAllCaps = false
            setTextColor(textPrimary)
            background = roundedDrawable(surfaceElevated, 10f, goldSoft, 1)
            setPadding(dp(10), dp(4), dp(10), dp(4))
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.leftMargin = dp(8)
            layoutParams = lp
            setOnClickListener {
                val r = ruleInput.text.toString().trim()
                if (r.isBlank()) return@setOnClickListener
                val rawRules = prefs.getString("match_rules_json", "[]") ?: "[]"
                val arr = try { org.json.JSONArray(rawRules) } catch (_: Exception) { org.json.JSONArray() }
                arr.put(r)
                prefs.edit().putString("match_rules_json", arr.toString()).apply()
                ruleInput.setText("")
                Toast.makeText(this@MainActivity, "به لیست خودکار اضافه شد (${arr.length()})", Toast.LENGTH_SHORT).show()
            }
        }
        ruleRow.addView(ruleInput)
        ruleRow.addView(addRuleBtn)

        val autoSwitch = Switch(this).apply {
            text = "ارسال خودکار پیام‌های لیست"
            isChecked = prefs.getBoolean("auto_forward_enabled", false)
            setTextColor(goldAccent)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6)
            layoutParams = lp
            setOnCheckedChangeListener { _, isChecked ->
                prefs.edit().putBoolean("auto_forward_enabled", isChecked).apply()
            }
        }
        autoCard.addView(phoneRow)
        autoCard.addView(ruleRow)
        autoCard.addView(autoSwitch)
        content.addView(autoCard)

        searchInput = EditText(this).apply {
            hint = "جستجو در فرستنده یا متن پیامک..."
            setHintTextColor(textMuted)
            setTextColor(textPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isSingleLine = true
            background = roundedDrawable(surfaceCard, 12f, Color.parseColor("#2A3242"), 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    applyFilter(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        content.addView(searchInput)

        progressBar = ProgressBar(this).apply {
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                topMargin = dp(24)
            }
        }
        content.addView(progressBar)

        emptyView = TextView(this).apply {
            text = "پیامکی برای نمایش وجود ندارد"
            setTextColor(textMuted)
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(dp(16), dp(36), dp(16), dp(16))
        }
        content.addView(emptyView)

        adapter = object : BaseAdapter() {
            override fun getCount(): Int = filteredMessages.size
            override fun getItem(position: Int): Any = filteredMessages[position]
            override fun getItemId(position: Int): Long = filteredMessages[position].id

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val item = filteredMessages[position]
                val checked = item.id in selectedIds

                val outer = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }
                val card = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    background = roundedDrawable(
                        if (checked) surfaceElevated else surfaceCard,
                        14f,
                        if (checked) goldAccent else Color.parseColor("#252D3D"),
                        1
                    )
                    setPadding(dp(10), dp(12), dp(12), dp(12))
                }

                val cb = CheckBox(this@MainActivity).apply {
                    isChecked = checked
                    setOnClickListener { toggleItem(item.id) }
                }

                val textCol = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setPadding(dp(6), 0, 0, 0)
                }

                val header = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }

                header.addView(TextView(this@MainActivity).apply {
                    text = item.address.take(1).uppercase().ifBlank { "?" }
                    setTextColor(goldAccent)
                    typeface = Typeface.DEFAULT_BOLD
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    background = roundedDrawable(Color.parseColor("#2E2A16"), 14f)
                    layoutParams = LinearLayout.LayoutParams(dp(26), dp(26))
                })

                header.addView(TextView(this@MainActivity).apply {
                    text = item.address.ifBlank { "ناشناس" }
                    setTextColor(textPrimary)
                    typeface = Typeface.DEFAULT_BOLD
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        leftMargin = dp(8)
                    }
                })

                header.addView(TextView(this@MainActivity).apply {
                    text = dateFmt.format(Date(item.date))
                    setTextColor(textMuted)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                })

                textCol.addView(header)
                textCol.addView(TextView(this@MainActivity).apply {
                    text = item.body
                    setTextColor(Color.parseColor("#D6DCE5"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                    setPadding(0, dp(6), 0, 0)
                })

                card.addView(cb)
                card.addView(textCol)
                card.setOnClickListener { toggleItem(item.id) }
                outer.addView(card)
                return outer
            }
        }

        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            clipToPadding = false
            setPadding(0, 0, 0, dp(14))
            this.adapter = this@MainActivity.adapter
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        content.addView(listView)
        root.addView(content)

        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(surfaceElevated)
            setPadding(dp(16), dp(12), dp(16), dp(14))
            visibility = View.GONE
        }
        selectedCountText = TextView(this).apply {
            text = "0 پیامک انتخاب شده"
            setTextColor(textPrimary)
            typeface = Typeface.DEFAULT_BOLD
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        sendBtn = Button(this).apply {
            text = "ارسال انتخاب‌شده‌ها"
            isAllCaps = false
            setTextColor(Color.parseColor("#141103"))
            typeface = Typeface.DEFAULT_BOLD
            background = roundedDrawable(goldAccent, 12f)
            setPadding(dp(16), dp(8), dp(16), dp(8))
            setOnClickListener { showSendDialog() }
        }
        bottomBar.addView(selectedCountText)
        bottomBar.addView(sendBtn)
        root.addView(bottomBar)

        setContentView(root)
        if (hasReadSms()) loadInbox() else { updatePermissionBadge(false); requestSmsPermissions() }
    }

    private fun toggleItem(id: Long) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun updateSelectionUi() {
        val count = selectedIds.size
        bottomBar.visibility = if (count > 0) View.VISIBLE else View.GONE
        selectedCountText.text = " پیامک انتخاب شده"
        val allSelected = filteredMessages.isNotEmpty() && filteredMessages.all { it.id in selectedIds }
        selectAllBtn.text = if (allSelected) "لغو انتخاب" else "انتخاب همه"
    }

    private fun updatePermissionBadge(granted: Boolean) {
        badgeText.text = if (granted) "READ_SMS فعال ()" else "READ_SMS غیرفعال"
        badgeText.setTextColor(if (granted) goldAccent else dangerColor)
    }

    private fun hasReadSms(): Boolean =
        checkSelfPermission(Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    private fun requestSmsPermissions() {
        val perms = mutableListOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.SEND_SMS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        requestPermissions(perms.toTypedArray(), permRequestCode)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == permRequestCode) {
            if (hasReadSms()) loadInbox() else {
                updatePermissionBadge(false)
                statusText.text = "دسترسی READ_SMS داده نشد. از آیکون تنظیمات فعال کنید."
                emptyView.text = "برای نمایش پیامک‌ها، مجوز خواندن پیامک را فعال کنید."
                emptyView.visibility = View.VISIBLE
            }
        }
    }

    private fun loadInbox() {
        progressBar.visibility = View.VISIBLE
        emptyView.visibility = View.GONE
        statusText.text = "در حال خواندن پیامک‌ها..."

        thread {
            val loaded = mutableListOf<SmsItem>()
            var providerError: String? = null

            try {
                val uri = android.net.Uri.parse("content://sms/inbox")
                val projection = arrayOf("_id", "address", "body", "date")
                contentResolver.query(uri, projection, "type=1", null, null)?.use { c ->
                    val idIdx = c.getColumnIndex("_id")
                    val addrIdx = c.getColumnIndex("address")
                    val bodyIdx = c.getColumnIndex("body")
                    val dateIdx = c.getColumnIndex("date")
                    while (c.moveToNext()) {
                        loaded.add(
                            SmsItem(
                                id = if (idIdx >= 0) c.getLong(idIdx) else 0L,
                                address = if (addrIdx >= 0) c.getString(addrIdx).orEmpty() else "",
                                body = if (bodyIdx >= 0) c.getString(bodyIdx).orEmpty() else "",
                                date = if (dateIdx >= 0) c.getLong(dateIdx) else 0L
                            )
                        )
                    }
                }
            } catch (e: Exception) {
                providerError = e.javaClass.simpleName
            }

            // خواندن پیامک‌های ذخیره‌شده از NotificationListenerService (برای دور زدن باگ sms_restricted در HyperOS)
            val prefs = getSharedPreferences("pulsesync_cache", MODE_PRIVATE)
            val raw = prefs.getString("items_json", "[]") ?: "[]"
            try {
                val arr = org.json.JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    loaded.add(
                        SmsItem(
                            id = o.optLong("id", i.toLong() + 900000L),
                            address = o.optString("address", ""),
                            body = o.optString("body", ""),
                            date = o.optLong("date", 0L)
                        )
                    )
                }
            } catch (_: Exception) {}

            loaded.sortByDescending { it.date }

            runOnUiThread {
                progressBar.visibility = View.GONE
                allMessages = loaded
                updatePermissionBadge(hasReadSms())
                if (loaded.isEmpty() && providerError != null) {
                    statusText.text = "Provider مسدود است ($providerError) — 🔔 را فعال کنید"
                    emptyView.text = "HyperOS کوئری مستقیم را با $providerError رد کرد.\nروی آیکون 🔔 بالا بزنید و دسترسی اعلان را برای SMS فعال کنید تا پیامک‌های جدید در لیست بیایند."
                    emptyView.visibility = View.VISIBLE
                } else {
                    statusText.text = "${loaded.size} پیامک بارگذاری شد"
                    applyFilter(searchInput.text?.toString().orEmpty())
                }
            }
        }
    }

    private fun applyFilter(query: String) {
        filteredMessages = if (query.isBlank()) allMessages else allMessages.filter {
            it.address.contains(query, ignoreCase = true) || it.body.contains(query, ignoreCase = true)
        }
        emptyView.visibility = if (filteredMessages.isEmpty()) View.VISIBLE else View.GONE
        if (filteredMessages.isEmpty() && allMessages.isEmpty()) emptyView.text = "هیچ پیامکی پیدا نشد."
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun showSendDialog() {
        val input = EditText(this).apply {
            hint = "شماره مقصد (مثلاً 0912...)"
            setTextColor(textPrimary)
            setHintTextColor(textMuted)
            isSingleLine = true
        }
        AlertDialog.Builder(this)
            .setTitle("ارسال  پیامک")
            .setView(input)
            .setPositiveButton("ارسال") { _, _ ->
                val dest = input.text?.toString()?.trim().orEmpty()
                if (dest.isBlank()) {
                    Toast.makeText(this, "شماره مقصد را وارد کنید", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val chosen = allMessages.filter { it.id in selectedIds }
                thread {
                    val sent = sendMessages(dest, chosen)
                    runOnUiThread {
                        Toast.makeText(this, " پیامک ارسال شد", Toast.LENGTH_SHORT).show()
                        selectedIds.clear()
                        updateSelectionUi()
                        adapter.notifyDataSetChanged()
                    }
                }
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun sendMessages(dest: String, items: List<SmsItem>): Int {
        val smsManager = getSystemService(SmsManager::class.java) ?: return 0
        var count = 0
        var lastError: String? = null
        for (m in items) {
            try {
                val text = "[${m.address}] ${m.body}".take(900)
                val parts = smsManager.divideMessage(text)
                val sentIntents = ArrayList<android.app.PendingIntent>(parts.size)
                for (i in parts.indices) {
                    val intent = Intent("com.example.smssync.SENT_ACTION").setPackage(packageName)
                    intent.data = Uri.parse("sms://$dest/$i")
                    sentIntents.add(
                        android.app.PendingIntent.getBroadcast(
                            this,
                            (System.currentTimeMillis() % Int.MAX_VALUE).toInt() + i,
                            intent,
                            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        )
                    )
                }
                smsManager.sendMultipartTextMessage(dest, null, parts, sentIntents, null)
                count++
            } catch (e: Exception) {
                lastError = "${e.javaClass.simpleName}: ${e.message}"
            }
        }
        if (lastError != null) {
            runOnUiThread {
                Toast.makeText(this, "خطای ارسال: $lastError", Toast.LENGTH_LONG).show()
            }
        }
        return count
    }

    private fun makeIconButton(symbol: String, color: Int, onClick: () -> Unit): TextView =
        TextView(this).apply {
            text = symbol
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(4), dp(10), dp(4))
            setOnClickListener { onClick() }
        }

    private fun roundedDrawable(fill: Int, radiusDp: Float, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()
}






