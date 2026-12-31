package com.example.smssync
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.telephony.SmsManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

data class SmsItem(val id: String, val address: String, val body: String, var checked: Boolean = false)

class MainActivity : AppCompatActivity() {
    private val smsItems = mutableListOf<SmsItem>()
    private lateinit var phoneInput: EditText
    private lateinit var statusText: TextView
    private lateinit var listView: ListView
    private lateinit var adapter: ArrayAdapter<String>

    private val permissionLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { g ->
        if (g[Manifest.permission.READ_SMS] == true) loadInboxSms()
        else statusText.text = getString(R.string.status_permission_denied)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("pulsesync_prefs", MODE_PRIVATE)
        val rootView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(28, 28, 28, 28) }
        rootView.addView(TextView(this).apply { text = getString(R.string.app_title_fa); textSize = 20f })
        statusText = TextView(this).apply { text = getString(R.string.status_checking_permissions); setPadding(0, 12, 0, 12) }
        rootView.addView(statusText)
        phoneInput = EditText(this).apply {
            hint = getString(R.string.hint_target_phone)
            inputType = android.text.InputType.TYPE_CLASS_PHONE
            setText(prefs.getString("target_phone", "") ?: "")
        }
        rootView.addView(phoneInput)
        val r1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 12, 0, 12) }
        val bSave = Button(this).apply { text = getString(R.string.btn_save_target) }
        val bAll = Button(this).apply { text = getString(R.string.btn_select_all) }
        r1.addView(bSave); r1.addView(bAll); rootView.addView(r1)
        val r2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, 0, 0, 12) }
        val bSend = Button(this).apply { text = getString(R.string.btn_send_selected) }
        val bSet = Button(this).apply { text = getString(R.string.btn_open_settings) }
        r2.addView(bSend); r2.addView(bSet); rootView.addView(r2)
        listView = ListView(this).apply { choiceMode = ListView.CHOICE_MODE_MULTIPLE }
        rootView.addView(listView, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(rootView)

        bSave.setOnClickListener {
            prefs.edit().putString("target_phone", phoneInput.text.toString().trim()).apply()
            Toast.makeText(this, getString(R.string.toast_target_saved), Toast.LENGTH_SHORT).show()
        }
        bAll.setOnClickListener {
            val s = smsItems.any { !it.checked }
            smsItems.forEachIndexed { i, it -> it.checked = s; listView.setItemChecked(i, s) }
        }
        bSend.setOnClickListener {
            val t = phoneInput.text.toString().trim()
            if (t.isEmpty()) { Toast.makeText(this, getString(R.string.toast_enter_phone), Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val sel = smsItems.filter { it.checked }
            if (sel.isEmpty()) { Toast.makeText(this, getString(R.string.toast_select_sms), Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            prefs.edit().putString("target_phone", t).apply()
            sendSelectedSms(t, sel)
        }
        bSet.setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply { data = Uri.fromParts("package", packageName, null) })
        }
        requestNeededPermissions()
    }

    private fun requestNeededPermissions() {
        val n = mutableListOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) n.add(Manifest.permission.POST_NOTIFICATIONS)
        val m = n.filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (m.isEmpty()) loadInboxSms() else permissionLauncher.launch(m.toTypedArray())
    }

    private fun loadInboxSms() {
        smsItems.clear()
        contentResolver.query(Uri.parse("content://sms/inbox"), arrayOf("_id", "address", "body"), null, null, "date DESC")?.use { c ->
            val iId = c.getColumnIndex("_id"); val iA = c.getColumnIndex("address"); val iB = c.getColumnIndex("body")
            while (c.moveToNext()) {
                val id = if (iId >= 0) c.getString(iId) else ""
                val a = if (iA >= 0) c.getString(iA) ?: getString(R.string.unknown_sender) else getString(R.string.unknown_sender)
                val b = if (iB >= 0) c.getString(iB) ?: "" else ""
                smsItems.add(SmsItem(id, a, b))
            }
        }
        adapter = ArrayAdapter(this, android.R.layout.simple_list_item_multiple_choice, smsItems.map { "${it.address}: ${it.body.take(80)}" })
        listView.adapter = adapter
        listView.setOnItemClickListener { _, _, p, _ -> smsItems[p].checked = listView.isItemChecked(p) }
        statusText.text = getString(R.string.status_loaded_count, smsItems.size)
    }

    private fun sendSelectedSms(t: String, sel: List<SmsItem>) {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, getString(R.string.toast_no_send_perm), Toast.LENGTH_SHORT).show()
            return
        }
        val mgr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
        var cnt = 0
        sel.forEach { it ->
            val parts = mgr.divideMessage(getString(R.string.forwarded_sms_format, it.address, it.body))
            mgr.sendMultipartTextMessage(t, null, parts, null, null)
            cnt++
        }
        statusText.text = getString(R.string.status_sent_count, cnt)
        Toast.makeText(this, statusText.text, Toast.LENGTH_SHORT).show()
    }
}