package com.example.smssync

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Activity
import android.app.Dialog
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.telephony.SmsManager
import android.text.Editable
import android.text.InputType
import android.text.TextUtils
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.animation.DecelerateInterpolator
import android.view.animation.LinearInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.*
import org.json.JSONArray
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

    // پالت رنگی Midnight Obsidian & Aurora Cyan-Indigo
    private val colBgDeep       = Color.parseColor("#060913")
    private val colGlassCard    = Color.parseColor("#BF111A2E")
    private val colGlassActive  = Color.parseColor("#DE172542")
    private val colGlassInput   = Color.parseColor("#A60B1120")
    private val colGlassBorder  = Color.parseColor("#29FFFFFF")
    private val colCyan         = Color.parseColor("#38BDF8")
    private val colIndigo       = Color.parseColor("#6366F1")
    private val colEmerald      = Color.parseColor("#10B981")
    private val colAmber        = Color.parseColor("#F59E0B")
    private val colRose         = Color.parseColor("#F43F5E")
    private val colTextPrimary  = Color.parseColor("#F8FAFC")
    private val colTextSub      = Color.parseColor("#94A3B8")
    private val colTextMuted    = Color.parseColor("#64748B")

    private lateinit var fontReg: Typeface
    private lateinit var fontMed: Typeface
    private lateinit var fontBold: Typeface
    private lateinit var prefs: SharedPreferences

    private val permRequestCode = 1001
    private var allMessages = listOf<SmsItem>()
    private var filteredMessages = listOf<SmsItem>()
    private val selectedIds = mutableSetOf<Long>()
    private val animatedPositions = mutableSetOf<Int>()
    private var currentTab = 0 // 0 = Messages, 1 = Automation
    private var dataReady = false
    private var splashDone = false

    // UI References
    private lateinit var mainContentRoot: LinearLayout
    private lateinit var splashOverlay: FrameLayout
    private lateinit var statusSubtitle: TextView
    private lateinit var liveDot: View
    private lateinit var liveBadgeText: TextView
    private lateinit var selectAllBtn: TextView
    private lateinit var searchInput: EditText
    private lateinit var listView: ListView
    private lateinit var emptyCard: LinearLayout
    private lateinit var bottomBar: LinearLayout
    private lateinit var selectedCountText: TextView
    private lateinit var tabMessagesBtn: LinearLayout
    private lateinit var tabAutoBtn: LinearLayout
    private lateinit var messagesPage: LinearLayout
    private lateinit var autoPage: ScrollView
    private lateinit var rulesContainer: LinearLayout
    private lateinit var rulesEmptyText: TextView
    private lateinit var autoMasterSubtitle: TextView
    private lateinit var adapter: BaseAdapter

    private val dateFmt = SimpleDateFormat("MM/dd • HH:mm", Locale.getDefault())
    private val mainHandler = Handler(Looper.getMainLooper())
    private var pulseAnimator: ObjectAnimator? = null

    private val smsSentReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val msg = when (resultCode) {
                RESULT_OK -> "پیامک با موفقیت به شبکه ارسال شد"
                SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "خطای ارسال: تنظیمات سیم‌کارت یا محدودیت HyperOS را چک کنید"
                SmsManager.RESULT_ERROR_NO_SERVICE -> "آنتن‌دهی شبکه در دسترس نیست"
                SmsManager.RESULT_ERROR_RADIO_OFF -> "حالت پرواز فعال است"
                SmsManager.RESULT_ERROR_NULL_PDU -> "خطای ساختار پیام (PDU)"
                else -> "ارسال پیامک ناموفق بود (کد $resultCode)"
            }
            Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            statusSubtitle.text = msg
        }
    }

    private val newSmsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            loadInbox(silent = true)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        window.statusBarColor = colBgDeep
        window.navigationBarColor = colBgDeep

        prefs = getSharedPreferences("pulsesync_cache", MODE_PRIVATE)
        loadVazirFonts()

        val rootFrame = FrameLayout(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        // لایه پس‌زمینه Ambient Glow برای عمق Glassmorphism
        rootFrame.addView(AmbientGlowBackground(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        })

        // لایه اصلی برنامه (تا پایان Splash مخفی و غیرفعال است)
        mainContentRoot = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            alpha = 0f
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        mainContentRoot.addView(buildTopHeader())
        mainContentRoot.addView(buildSegmentedTabs())

        val pageHost = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        messagesPage = buildMessagesPage()
        autoPage = buildAutomationPage()
        autoPage.visibility = View.GONE
        pageHost.addView(messagesPage)
        pageHost.addView(autoPage)
        mainContentRoot.addView(pageHost)

        bottomBar = buildFloatingBottomBar()
        mainContentRoot.addView(bottomBar)

        rootFrame.addView(mainContentRoot)

        // لایه Splash Loader مسدودکننده
        splashOverlay = buildBlockingSplashOverlay()
        rootFrame.addView(splashOverlay)

        setContentView(rootFrame)

        registerReceiversSafe()
        requestNeededPermissionsIfMissing()
        loadInbox(silent = false)
        startSplashSequence()
    }

    override fun onDestroy() {
        super.onDestroy()
        pulseAnimator?.cancel()
        try { unregisterReceiver(smsSentReceiver) } catch (_: Exception) {}
        try { unregisterReceiver(newSmsReceiver) } catch (_: Exception) {}
    }

    private fun registerReceiversSafe() {
        val sentFilter = IntentFilter("com.example.smssync.SENT_ACTION")
        val newFilter = IntentFilter("com.example.smssync.NEW_SMS_CACHED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(smsSentReceiver, sentFilter, Context.RECEIVER_NOT_EXPORTED)
            registerReceiver(newSmsReceiver, newFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(smsSentReceiver, sentFilter)
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(newSmsReceiver, newFilter)
        }
    }

    private fun loadVazirFonts() {
        fontReg = try { Typeface.createFromAsset(assets, "fonts/Vazirmatn-Regular.ttf") } catch (_: Exception) { Typeface.SANS_SERIF }
        fontMed = try { Typeface.createFromAsset(assets, "fonts/Vazirmatn-Medium.ttf") } catch (_: Exception) { fontReg }
        fontBold = try { Typeface.createFromAsset(assets, "fonts/Vazirmatn-Bold.ttf") } catch (_: Exception) { Typeface.create(fontReg, Typeface.BOLD) }
    }

    // ==================== Blocking Splash Loader ====================
    private fun buildBlockingSplashOverlay(): FrameLayout {
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(colBgDeep)
            isClickable = true
            isFocusable = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        overlay.addView(AmbientGlowBackground(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        })

        val centerCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        }

        val emblemBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96))
        }
        val outerRing = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.TRANSPARENT)
                setStroke(dp(2), colCyan)
            }
            layoutParams = FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER)
        }
        val innerBadge = FrameLayout(this).apply {
            background = gradientDrawable(intArrayOf(colCyan, colIndigo), 28f)
            layoutParams = FrameLayout.LayoutParams(dp(72), dp(72), Gravity.CENTER)
            elevation = dp(12).toFloat()
        }
        innerBadge.addView(makeVectorIcon(R.drawable.ic_logo, Color.WHITE, 34))
        emblemBox.addView(outerRing)
        emblemBox.addView(innerBadge)

        ObjectAnimator.ofFloat(outerRing, "scaleX", 0.92f, 1.12f).apply {
            duration = 750
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        ObjectAnimator.ofFloat(outerRing, "scaleY", 0.92f, 1.12f).apply {
            duration = 750
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }
        ObjectAnimator.ofFloat(outerRing, "alpha", 0.85f, 0.2f).apply {
            duration = 750
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            start()
        }

        val title = TextView(this).apply {
            text = "SMS"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 28f)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(18)
            layoutParams = lp
        }
        val sub = TextView(this).apply {
            text = "در حال آماده‌سازی سرویس هوشمند..."
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            val lp = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            lp.topMargin = dp(6)
            layoutParams = lp
        }

        val track = FrameLayout(this).apply {
            background = glassDrawable(Color.parseColor("#33FFFFFF"), 6f, Color.TRANSPARENT, 0)
            layoutParams = LinearLayout.LayoutParams(dp(180), dp(5)).apply { topMargin = dp(24) }
        }
        val fillBar = View(this).apply {
            tag = "splash_bar"
            background = gradientDrawable(intArrayOf(colCyan, colIndigo), 6f)
            layoutParams = FrameLayout.LayoutParams(dp(10), dp(5))
        }
        track.addView(fillBar)

        centerCol.addView(emblemBox)
        centerCol.addView(title)
        centerCol.addView(sub)
        centerCol.addView(track)
        overlay.addView(centerCol)
        return overlay
    }

    private fun startSplashSequence() {
        val fillBar = splashOverlay.findViewWithTag<View>("splash_bar")
        ValueAnimator.ofInt(dp(12), dp(180)).apply {
            duration = 950
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                val lp = fillBar.layoutParams
                lp.width = anim.animatedValue as Int
                fillBar.layoutParams = lp
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    splashDone = true
                    tryDismissSplash()
                }
            })
            start()
        }
    }

    private fun tryDismissSplash() {
        if (!splashDone || !dataReady || splashOverlay.visibility == View.GONE) return
        splashOverlay.animate()
            .alpha(0f)
            .scaleX(1.06f)
            .scaleY(1.06f)
            .setDuration(320)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction {
                splashOverlay.visibility = View.GONE
                mainContentRoot.animate()
                    .alpha(1f)
                    .setDuration(260)
                    .start()
            }
            .start()
    }

    // ==================== Top Header ====================
    private fun buildTopHeader(): LinearLayout {
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(14), dp(16), dp(10))
        }

        val logoContainer = FrameLayout(this).apply {
            background = gradientDrawable(intArrayOf(colCyan, colIndigo), 14f)
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
            elevation = dp(6).toFloat()
        }
        logoContainer.addView(makeVectorIcon(R.drawable.ic_logo, Color.WHITE, 22))

        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(12)
                marginEnd = dp(8)
            }
        }
        titleCol.addView(TextView(this).apply {
            text = "SMS"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.START
        })
        statusSubtitle = TextView(this).apply {
            text = "آماده دریافت پیامک‌ها"
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.START
        }
        titleCol.addView(statusSubtitle)

        val refreshBtn = makeGlassIconButton(R.drawable.ic_refresh, colCyan) { view ->
            view.animate().rotationBy(360f).setDuration(480).setInterpolator(DecelerateInterpolator()).start()
            animatedPositions.clear()
            loadInbox(silent = false)
        }
        val bellBtn = makeGlassIconButton(R.drawable.ic_bell, colAmber) { view ->
            bounceView(view)
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }
        val settingsBtn = makeGlassIconButton(R.drawable.ic_settings, colTextSub) { view ->
            bounceView(view)
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
            })
        }

        header.addView(logoContainer)
        header.addView(titleCol)
        header.addView(refreshBtn)
        header.addView(bellBtn)
        header.addView(settingsBtn)
        return header
    }

    // ==================== Segmented Glass Tabs ====================
    private fun buildSegmentedTabs(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = glassDrawable(colGlassCard, 16f, colGlassBorder, 1)
            setPadding(dp(4), dp(4), dp(4), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(10)
            }
        }

        tabMessagesBtn = makeTabItem("صندوق پیام‌ها", R.drawable.ic_inbox) { switchTab(0) }
        tabAutoBtn = makeTabItem("ارسال خودکار", R.drawable.ic_bolt) { switchTab(1) }

        bar.addView(tabMessagesBtn)
        bar.addView(tabAutoBtn)
        updateTabStyles()
        return bar
    }

    private fun makeTabItem(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                bounceView(this)
                onClick()
            }
        }
        val iv = makeVectorIcon(iconRes, colTextSub, 18).apply { tag = "tab_icon" }
        val tv = TextView(this).apply {
            tag = "tab_label"
            text = label
            typeface = fontMed
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setPadding(dp(6), 0, dp(6), 0)
        }
        item.addView(iv)
        item.addView(tv)
        return item
    }

    private fun switchTab(index: Int) {
        if (currentTab == index) return
        currentTab = index
        updateTabStyles()
        val incoming = if (index == 0) messagesPage else autoPage
        val outgoing = if (index == 0) autoPage else messagesPage

        outgoing.visibility = View.GONE
        incoming.visibility = View.VISIBLE
        incoming.alpha = 0f
        incoming.translationY = dp(12).toFloat()
        incoming.animate()
            .alpha(1f)
            .translationY(0f)
            .setDuration(240)
            .setInterpolator(DecelerateInterpolator())
            .start()

        if (index == 1) {
            bottomBar.visibility = View.GONE
            refreshRulesUi()
        } else {
            updateSelectionUi()
        }
    }

    private fun updateTabStyles() {
        listOf(tabMessagesBtn to 0, tabAutoBtn to 1).forEach { (tab, idx) ->
            val active = (currentTab == idx)
            tab.background = if (active) {
                gradientDrawable(intArrayOf(colCyan, colIndigo), 12f)
            } else {
                ColorDrawable(Color.TRANSPARENT)
            }
            val iv = tab.findViewWithTag<ImageView>("tab_icon")
            val tv = tab.findViewWithTag<TextView>("tab_label")
            val tint = if (active) Color.WHITE else colTextSub
            iv.drawable?.mutate()?.setTint(tint)
            tv.setTextColor(tint)
            tv.typeface = if (active) fontBold else fontMed
        }
    }

    // ==================== Tab 0: Messages Page ====================
    private fun buildMessagesPage(): LinearLayout {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), 0, dp(16), 0)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        // نوار وضعیت زنده + انتخاب همه
        val statusBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(colGlassCard, 16f, colGlassBorder, 1)
            setPadding(dp(14), dp(10), dp(10), dp(10))
        }

        liveDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colEmerald)
            }
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(8) }
        }
        liveBadgeText = TextView(this).apply {
            text = "۰ پیامک"
            typeface = fontMed
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            gravity = Gravity.START
        }
        selectAllBtn = TextView(this).apply {
            text = "انتخاب همه"
            typeface = fontBold
            setTextColor(colCyan)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            background = glassDrawable(Color.parseColor("#2438BDF8"), 10f, Color.parseColor("#5538BDF8"), 1)
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener {
                bounceView(this)
                val allSelected = filteredMessages.isNotEmpty() && filteredMessages.all { it.id in selectedIds }
                if (allSelected) selectedIds.clear() else filteredMessages.forEach { selectedIds.add(it.id) }
                updateSelectionUi()
                adapter.notifyDataSetChanged()
            }
        }
        statusBar.addView(liveDot)
        statusBar.addView(liveBadgeText)
        statusBar.addView(selectAllBtn)
        page.addView(statusBar)

        // کادر جستجوی شیشه‌ای با آیکون وکتوری
        val searchBox = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(colGlassInput, 14f, colGlassBorder, 1)
            setPadding(dp(12), dp(4), dp(12), dp(4))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(10)
                bottomMargin = dp(10)
            }
        }
        searchBox.addView(makeVectorIcon(R.drawable.ic_search, colTextMuted, 20))
        searchInput = EditText(this).apply {
            hint = "جستجو در فرستنده یا متن پیامک..."
            typeface = fontReg
            setHintTextColor(colTextMuted)
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            background = null
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            setPadding(dp(8), dp(10), dp(8), dp(10))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    applyFilter(s?.toString().orEmpty())
                }
                override fun afterTextChanged(s: Editable?) {}
            })
        }
        searchBox.addView(searchInput)
        page.addView(searchBox)

        // کارت حالت خالی
        emptyCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = glassDrawable(colGlassCard, 20f, colGlassBorder, 1)
            setPadding(dp(24), dp(28), dp(24), dp(28))
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        val emptyIconHolder = FrameLayout(this).apply {
            background = glassDrawable(Color.parseColor("#2438BDF8"), 22f, Color.parseColor("#4438BDF8"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        emptyIconHolder.addView(makeVectorIcon(R.drawable.ic_inbox, colCyan, 28))
        emptyCard.addView(emptyIconHolder)
        emptyCard.addView(TextView(this).apply {
            text = "هنوز پیامکی ثبت نشده است"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(6))
        })
        emptyCard.addView(TextView(this).apply {
            text = "هر پیامک جدیدی که اعلان بدهد به‌صورت خودکار اینجا نمایش داده می‌شود. اگر دسترسی اعلان روشن نیست از دکمه زیر فعال کنید."
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.CENTER
            setLineSpacing(dp(4).toFloat(), 1f)
        })
        emptyCard.addView(makePrimaryButton("تنظیم دسترسی اعلان", R.drawable.ic_bell) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        })
        page.addView(emptyCard)

        // آداپتر کارت‌های شیشه‌ای پیامک با انیمیشن پله‌ای
        adapter = object : BaseAdapter() {
            override fun getCount(): Int = filteredMessages.size
            override fun getItem(position: Int): Any = filteredMessages[position]
            override fun getItemId(position: Int): Long = filteredMessages[position].id

            override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
                val item = filteredMessages[position]
                val checked = item.id in selectedIds

                val wrapper = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(0, dp(4), 0, dp(4))
                }

                val card = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.TOP
                    background = glassDrawable(
                        if (checked) colGlassActive else colGlassCard,
                        18f,
                        if (checked) colCyan else colGlassBorder,
                        if (checked) 2 else 1
                    )
                    setPadding(dp(12), dp(14), dp(12), dp(14))
                    setOnClickListener {
                        bounceView(this)
                        toggleItem(item.id)
                    }
                }

                // چک‌باکس دایره‌ای سفارشی با آیکون تیک
                val checkCircle = FrameLayout(this@MainActivity).apply {
                    background = if (checked) {
                        gradientDrawable(intArrayOf(colCyan, colIndigo), 12f)
                    } else {
                        glassDrawable(Color.parseColor("#1AFFFFFF"), 12f, colTextMuted, 1)
                    }
                    layoutParams = LinearLayout.LayoutParams(dp(24), dp(24)).apply {
                        topMargin = dp(3)
                        marginEnd = dp(10)
                    }
                }
                if (checked) {
                    checkCircle.addView(makeVectorIcon(R.drawable.ic_check, Color.WHITE, 15))
                }

                // آواتار دایره‌ای گرادیانی
                val avatar = TextView(this@MainActivity).apply {
                    text = item.address.take(1).uppercase().ifBlank { "S" }
                    typeface = fontBold
                    setTextColor(Color.WHITE)
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    background = gradientDrawable(
                        if (checked) intArrayOf(colEmerald, colCyan) else intArrayOf(colIndigo, Color.parseColor("#3B82F6")),
                        18f
                    )
                    layoutParams = LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                        marginEnd = dp(10)
                    }
                }

                val textCol = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                }

                val topRow = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                }
                topRow.addView(TextView(this@MainActivity).apply {
                    text = item.address.ifBlank { "ناشناس" }
                    typeface = fontBold
                    setTextColor(colTextPrimary)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.START
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                })
                topRow.addView(TextView(this@MainActivity).apply {
                    text = dateFmt.format(Date(item.date))
                    typeface = fontReg
                    setTextColor(colCyan)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
                    background = glassDrawable(Color.parseColor("#1A38BDF8"), 8f)
                    setPadding(dp(7), dp(2), dp(7), dp(2))
                })

                val bodyTv = TextView(this@MainActivity).apply {
                    text = item.body
                    typeface = fontReg
                    setTextColor(Color.parseColor("#E2E8F0"))
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                    maxLines = 4
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.START
                    setLineSpacing(dp(4).toFloat(), 1f)
                    setPadding(0, dp(7), 0, 0)
                }

                textCol.addView(topRow)
                textCol.addView(bodyTv)

                card.addView(checkCircle)
                card.addView(avatar)
                card.addView(textCol)
                wrapper.addView(card)

                if (position !in animatedPositions) {
                    animatedPositions.add(position)
                    wrapper.alpha = 0f
                    wrapper.translationY = dp(20).toFloat()
                    wrapper.animate()
                        .alpha(1f)
                        .translationY(0f)
                        .setDuration(260)
                        .setStartDelay((position.coerceAtMost(8) * 30).toLong())
                        .setInterpolator(DecelerateInterpolator())
                        .start()
                }
                return wrapper
            }
        }

        listView = ListView(this).apply {
            divider = null
            dividerHeight = 0
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, dp(2), 0, dp(20))
            this.adapter = this@MainActivity.adapter
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        page.addView(listView)
        return page
    }

    // ==================== Tab 1: Automation & Rules Page ====================
    private fun buildAutomationPage(): ScrollView {
        val scroll = ScrollView(this).apply {
            overScrollMode = View.OVER_SCROLL_NEVER
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        }
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(2), dp(16), dp(28))
        }

        // کارت ۱: کلید اصلی ارسال خودکار
        val masterCard = makeGlassSectionCard(colEmerald)
        val masterRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val boltBadge = FrameLayout(this).apply {
            background = glassDrawable(Color.parseColor("#2610B981"), 14f, Color.parseColor("#5510B981"), 1)
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) }
        }
        boltBadge.addView(makeVectorIcon(R.drawable.ic_bolt, colEmerald, 24))

        val masterTexts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        masterTexts.addView(TextView(this).apply {
            text = "ارسال خودکار پیامک"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.START
        })
        autoMasterSubtitle = TextView(this).apply {
            text = if (prefs.getBoolean("auto_forward_enabled", false)) "سرویس فعال است و پیام‌ها را خودکار می‌فرستد" else "سرویس غیرفعال است"
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.START
        }
        masterTexts.addView(autoMasterSubtitle)

        val masterToggle = GlassToggleView(this, prefs.getBoolean("auto_forward_enabled", false)) { enabled ->
            prefs.edit().putBoolean("auto_forward_enabled", enabled).apply()
            autoMasterSubtitle.text = if (enabled) "سرویس فعال است و پیام‌ها را خودکار می‌فرستد" else "سرویس غیرفعال است"
            updateLiveStatusBadge()
        }
        masterRow.addView(boltBadge)
        masterRow.addView(masterTexts)
        masterRow.addView(masterToggle)
        masterCard.addView(masterRow)

        // ردیف فرعی: ارسال همه پیامک‌ها بدون فیلتر
        val allRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(14), 0, 0)
        }
        allRow.addView(TextView(this).apply {
            text = "ارسال تمام پیامک‌ها (بدون نیاز به فیلتر لیست)"
            typeface = fontMed
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        val forwardAllToggle = GlassToggleView(this, prefs.getBoolean("forward_all_enabled", false)) { enabled ->
            prefs.edit().putBoolean("forward_all_enabled", enabled).apply()
            Toast.makeText(this, if (enabled) "همه پیامک‌های ورودی خودکار ارسال می‌شوند" else "فقط پیامک‌های موجود در لیست ارسال می‌شوند", Toast.LENGTH_SHORT).show()
        }
        allRow.addView(forwardAllToggle)
        masterCard.addView(allRow)
        col.addView(masterCard)

        // کارت ۲: شماره مقصد ذخیره‌شده
        val phoneCard = makeGlassSectionCard(colGlassBorder)
        phoneCard.addView(makeSectionHeader("شماره مقصد ذخیره‌شده", R.drawable.ic_phone, colCyan))

        val phoneInput = EditText(this).apply {
            hint = "+989123456789"
            setText(prefs.getString("target_phone", ""))
            typeface = fontMed
            setHintTextColor(colTextMuted)
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = glassDrawable(colGlassInput, 12f, colGlassBorder, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val phoneActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        val saveBtn = makePrimaryButton("ذخیره شماره", R.drawable.ic_check) {
            val num = phoneInput.text.toString().replace("\\s+".toRegex(), "")
            if (num.isBlank()) {
                Toast.makeText(this, "شماره مقصد را وارد کنید", Toast.LENGTH_SHORT).show()
                return@makePrimaryButton
            }
            prefs.edit().putString("target_phone", num).apply()
            Toast.makeText(this, "شماره $num ذخیره شد", Toast.LENGTH_SHORT).show()
            updateLiveStatusBadge()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        val testSendBtn = makeSecondaryButton("تست ارسال", R.drawable.ic_send) {
            val num = phoneInput.text.toString().replace("\\s+".toRegex(), "")
            if (num.isBlank()) {
                Toast.makeText(this, "ابتدا شماره مقصد را وارد کنید", Toast.LENGTH_SHORT).show()
                return@makeSecondaryButton
            }
            prefs.edit().putString("target_phone", num).apply()
            thread {
                sendMessages(num, listOf(SmsItem(System.currentTimeMillis(), "SMS", "پیامک تستی برای اطمینان از ارسال خودکار", System.currentTimeMillis())))
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        phoneActions.addView(saveBtn)
        phoneActions.addView(testSendBtn)
        phoneCard.addView(phoneInput)
        phoneCard.addView(phoneActions)
        col.addView(phoneCard)

        // کارت ۳: لیست پیام‌ها / کلمات کلیدی / فرستنده‌های خودکار
        val rulesCard = makeGlassSectionCard(colGlassBorder)
        rulesCard.addView(makeSectionHeader("لیست پیام‌ها و فرستنده‌های خودکار", R.drawable.ic_filter, colIndigo))
        rulesCard.addView(TextView(this).apply {
            text = "هر پیامکی که فرستنده یا متن آن شامل یکی از موارد زیر باشد، بلافاصله و خودکار به شماره مقصد فرستاده می‌شود."
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.START
            setLineSpacing(dp(3).toFloat(), 1f)
            setPadding(0, dp(6), 0, dp(10))
        })

        val addRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val ruleInput = EditText(this).apply {
            hint = "نام بانک، فرستنده یا متن پیام..."
            typeface = fontReg
            setHintTextColor(colTextMuted)
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            isSingleLine = true
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            background = glassDrawable(colGlassInput, 12f, colGlassBorder, 1)
            setPadding(dp(12), dp(11), dp(12), dp(11))
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        }
        val addBtn = FrameLayout(this).apply {
            background = gradientDrawable(intArrayOf(colCyan, colIndigo), 12f)
            layoutParams = LinearLayout.LayoutParams(dp(46), dp(46))
            setOnClickListener {
                bounceView(this)
                val r = ruleInput.text.toString().trim()
                if (r.isBlank()) return@setOnClickListener
                val arr = getSavedRules()
                arr.put(r)
                prefs.edit().putString("match_rules_json", arr.toString()).apply()
                ruleInput.setText("")
                refreshRulesUi()
            }
        }
        addBtn.addView(makeVectorIcon(R.drawable.ic_plus, Color.WHITE, 22))
        addRow.addView(ruleInput)
        addRow.addView(addBtn)
        rulesCard.addView(addRow)

        rulesEmptyText = TextView(this).apply {
            text = "لیست خالی است؛ اولین مورد را اضافه کنید."
            typeface = fontReg
            setTextColor(colTextMuted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            gravity = Gravity.CENTER
            setPadding(0, dp(14), 0, dp(4))
        }
        rulesContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, 0)
        }
        rulesCard.addView(rulesEmptyText)
        rulesCard.addView(rulesContainer)
        col.addView(rulesCard)

        // کارت ۴: مدیریت کش و دسترسی‌ها
        val toolsCard = makeGlassSectionCard(colGlassBorder)
        toolsCard.addView(makeSectionHeader("ابزارها و دسترسی‌ها", R.drawable.ic_shield, colAmber))
        val toolRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(10) }
        }
        toolRow.addView(makeSecondaryButton("دسترسی اعلان", R.drawable.ic_bell) {
            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        })
        toolRow.addView(makeDangerButton("پاک‌سازی پیام‌ها", R.drawable.ic_trash) {
            prefs.edit().putString("items_json", "[]").apply()
            selectedIds.clear()
            loadInbox(silent = false)
            Toast.makeText(this, "لیست پیامک‌ها پاک شد", Toast.LENGTH_SHORT).show()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        toolsCard.addView(toolRow)
        col.addView(toolsCard)

        scroll.addView(col)
        refreshRulesUi()
        return scroll
    }

    private fun getSavedRules(): JSONArray {
        val raw = prefs.getString("match_rules_json", "[]") ?: "[]"
        return try { JSONArray(raw) } catch (_: Exception) { JSONArray() }
    }

    private fun refreshRulesUi() {
        rulesContainer.removeAllViews()
        val arr = getSavedRules()
        rulesEmptyText.visibility = if (arr.length() == 0) View.VISIBLE else View.GONE
        for (i in 0 until arr.length()) {
            val textRule = arr.optString(i, "")
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = glassDrawable(Color.parseColor("#18FFFFFF"), 12f, colGlassBorder, 1)
                setPadding(dp(12), dp(9), dp(8), dp(9))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(8) }
            }
            row.addView(TextView(this).apply {
                text = textRule
                typeface = fontMed
                setTextColor(colTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                gravity = Gravity.START
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
            val delBtn = FrameLayout(this).apply {
                background = glassDrawable(Color.parseColor("#24F43F5E"), 10f)
                layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
                setOnClickListener {
                    val next = JSONArray()
                    for (j in 0 until arr.length()) if (j != i) next.put(arr.get(j))
                    prefs.edit().putString("match_rules_json", next.toString()).apply()
                    refreshRulesUi()
                }
            }
            delBtn.addView(makeVectorIcon(R.drawable.ic_trash, colRose, 17))
            row.addView(delBtn)
            rulesContainer.addView(row)
        }
    }

    // ==================== Floating Bottom Action Bar ====================
    private fun buildFloatingBottomBar(): LinearLayout {
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = glassDrawable(colGlassActive, 20f, colCyan, 1)
            setPadding(dp(16), dp(12), dp(14), dp(12))
            elevation = dp(12).toFloat()
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = dp(16)
                marginEnd = dp(16)
                bottomMargin = dp(14)
                topMargin = dp(6)
            }
        }
        selectedCountText = TextView(this).apply {
            text = "۰ پیامک انتخاب شده"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            gravity = Gravity.START
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val sendBtn = makePrimaryButton("ارسال", R.drawable.ic_send) {
            showGlassSendDialog()
        }
        bar.addView(selectedCountText)
        bar.addView(sendBtn)
        return bar
    }

    private fun showGlassSendDialog() {
        val dialog = Dialog(this)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            background = glassDrawable(Color.parseColor("#F0111A2E"), 22f, colCyan, 1)
            setPadding(dp(20), dp(20), dp(20), dp(18))
            layoutParams = ViewGroup.LayoutParams(dp(310), ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        card.addView(TextView(this).apply {
            text = "ارسال ${selectedIds.size} پیامک انتخاب‌شده"
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            gravity = Gravity.START
        })
        card.addView(TextView(this).apply {
            text = "شماره مقصد را تایید یا ویرایش کنید:"
            typeface = fontReg
            setTextColor(colTextSub)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            gravity = Gravity.START
            setPadding(0, dp(6), 0, dp(12))
        })
        val destInput = EditText(this).apply {
            hint = "+98912..."
            setText(prefs.getString("target_phone", ""))
            typeface = fontMed
            setTextColor(colTextPrimary)
            setHintTextColor(colTextMuted)
            inputType = InputType.TYPE_CLASS_PHONE
            isSingleLine = true
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            background = glassDrawable(colGlassInput, 12f, colGlassBorder, 1)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        card.addView(destInput)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(16) }
        }
        btnRow.addView(makePrimaryButton("ارسال الان", R.drawable.ic_send) {
            val dest = destInput.text.toString().replace("\\s+".toRegex(), "")
            if (dest.isBlank()) {
                Toast.makeText(this, "شماره مقصد را وارد کنید", Toast.LENGTH_SHORT).show()
                return@makePrimaryButton
            }
            prefs.edit().putString("target_phone", dest).apply()
            val chosen = allMessages.filter { it.id in selectedIds }
            dialog.dismiss()
            thread {
                val queued = sendMessages(dest, chosen)
                runOnUiThread {
                    if (queued > 0) {
                        statusSubtitle.text = "$queued پیامک به صف ارسال رفت..."
                    }
                    selectedIds.clear()
                    updateSelectionUi()
                    adapter.notifyDataSetChanged()
                }
            }
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = dp(8) }
        })
        btnRow.addView(makeSecondaryButton("انصراف", R.drawable.ic_trash) {
            dialog.dismiss()
        }.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        card.addView(btnRow)
        dialog.setContentView(card)
        dialog.show()
    }

    // ==================== Core Logic ====================
    private fun toggleItem(id: Long) {
        if (id in selectedIds) selectedIds.remove(id) else selectedIds.add(id)
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun updateSelectionUi() {
        val count = selectedIds.size
        selectedCountText.text = "$count پیامک انتخاب شده"
        val allSelected = filteredMessages.isNotEmpty() && filteredMessages.all { it.id in selectedIds }
        selectAllBtn.text = if (allSelected) "لغو انتخاب" else "انتخاب همه"

        if (currentTab == 0 && count > 0) {
            if (bottomBar.visibility != View.VISIBLE) {
                bottomBar.visibility = View.VISIBLE
                bottomBar.alpha = 0f
                bottomBar.translationY = dp(40).toFloat()
                bottomBar.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setDuration(220)
                    .setInterpolator(OvershootInterpolator(0.9f))
                    .start()
            }
        } else if (bottomBar.visibility == View.VISIBLE) {
            bottomBar.animate()
                .alpha(0f)
                .translationY(dp(40).toFloat())
                .setDuration(180)
                .withEndAction { bottomBar.visibility = View.GONE }
                .start()
        }
    }

    private fun updateLiveStatusBadge() {
        val autoOn = prefs.getBoolean("auto_forward_enabled", false)
        val dotDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (autoOn) colEmerald else colAmber)
        }
        liveDot.background = dotDrawable
        pulseAnimator?.cancel()
        if (autoOn) {
            pulseAnimator = ObjectAnimator.ofFloat(liveDot, "alpha", 1f, 0.25f).apply {
                duration = 900
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        } else {
            liveDot.alpha = 1f
        }
        val stateLabel = if (autoOn) "خودکار فعال" else "حالت دستی"
        liveBadgeText.text = "${allMessages.size} پیامک • $stateLabel"
    }

    private fun loadInbox(silent: Boolean) {
        if (!silent) statusSubtitle.text = "در حال به‌روزرسانی صندوق..."
        thread {
            val loaded = mutableListOf<SmsItem>()
            val raw = prefs.getString("items_json", "[]") ?: "[]"
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    loaded.add(
                        SmsItem(
                            id = o.optLong("id", i.toLong() + 1000L),
                            address = o.optString("address", ""),
                            body = o.optString("body", ""),
                            date = o.optLong("date", 0L)
                        )
                    )
                }
            } catch (_: Exception) {}
            loaded.sortByDescending { it.date }

            mainHandler.post {
                allMessages = loaded
                updateLiveStatusBadge()
                statusSubtitle.text = if (loaded.isEmpty()) "در انتظار دریافت اعلان پیامک" else "${loaded.size} پیامک آماده مدیریت"
                applyFilter(searchInput.text?.toString().orEmpty())
                dataReady = true
                tryDismissSplash()
            }
        }
    }

    private fun applyFilter(query: String) {
        filteredMessages = if (query.isBlank()) allMessages else allMessages.filter {
            it.address.contains(query, ignoreCase = true) || it.body.contains(query, ignoreCase = true)
        }
        emptyCard.visibility = if (filteredMessages.isEmpty()) View.VISIBLE else View.GONE
        listView.visibility = if (filteredMessages.isEmpty()) View.GONE else View.VISIBLE
        updateSelectionUi()
        adapter.notifyDataSetChanged()
    }

    private fun sendMessages(dest: String, items: List<SmsItem>): Int {
        if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
            runOnUiThread {
                Toast.makeText(this, "مجوز SEND_SMS فعال نیست", Toast.LENGTH_LONG).show()
                requestNeededPermissionsIfMissing()
            }
            return 0
        }
        val smsManager: SmsManager = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(SmsManager::class.java) ?: return 0
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
        var count = 0
        var lastErr: String? = null
        for (m in items) {
            try {
                val text = "[${m.address}] ${m.body}".take(900)
                val parts = smsManager.divideMessage(text)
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
                count++
            } catch (e: Exception) {
                lastErr = "${e.javaClass.simpleName}: ${e.message}"
            }
        }
        if (lastErr != null) {
            runOnUiThread {
                Toast.makeText(this, "خطا: $lastErr", Toast.LENGTH_LONG).show()
            }
        }
        return count
    }

    private fun requestNeededPermissionsIfMissing() {
        val needed = mutableListOf<String>()
        listOf(
            Manifest.permission.READ_SMS,
            Manifest.permission.RECEIVE_SMS,
            Manifest.permission.SEND_SMS
        ).forEach {
            if (checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED) needed.add(it)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            needed.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (needed.isNotEmpty()) requestPermissions(needed.toTypedArray(), permRequestCode)
    }

    // ==================== Reusable UI Helpers ====================
    private fun makeGlassSectionCard(borderColor: Int): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = glassDrawable(colGlassCard, 20f, borderColor, 1)
            setPadding(dp(16), dp(16), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(12) }
        }

    private fun makeSectionHeader(title: String, iconRes: Int, accent: Int): LinearLayout {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val iconHolder = FrameLayout(this).apply {
            background = glassDrawable(Color.argb(40, Color.red(accent), Color.green(accent), Color.blue(accent)), 10f)
            layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply { marginEnd = dp(10) }
        }
        iconHolder.addView(makeVectorIcon(iconRes, accent, 18))
        row.addView(iconHolder)
        row.addView(TextView(this).apply {
            text = title
            typeface = fontBold
            setTextColor(colTextPrimary)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            gravity = Gravity.START
        })
        return row
    }

    private fun makeGlassIconButton(iconRes: Int, tint: Int, onClick: (View) -> Unit): FrameLayout {
        val box = FrameLayout(this).apply {
            background = glassDrawable(colGlassCard, 12f, colGlassBorder, 1)
            layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply { marginStart = dp(8) }
            setOnClickListener { onClick(this) }
        }
        box.addView(makeVectorIcon(iconRes, tint, 20))
        return box
    }

    private fun makePrimaryButton(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = gradientDrawable(intArrayOf(colCyan, colIndigo), 13f)
            setPadding(dp(16), dp(11), dp(16), dp(11))
            elevation = dp(4).toFloat()
            setOnClickListener {
                bounceView(this)
                onClick()
            }
            addView(makeVectorIcon(iconRes, Color.WHITE, 17))
            addView(TextView(this@MainActivity).apply {
                text = label
                typeface = fontBold
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(6), 0, dp(6), 0)
            })
        }
    }

    private fun makeSecondaryButton(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = glassDrawable(Color.parseColor("#1FFFFFFF"), 13f, colGlassBorder, 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener {
                bounceView(this)
                onClick()
            }
            addView(makeVectorIcon(iconRes, colCyan, 17))
            addView(TextView(this@MainActivity).apply {
                text = label
                typeface = fontMed
                setTextColor(colTextPrimary)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(6), 0, dp(6), 0)
            })
        }
    }

    private fun makeDangerButton(label: String, iconRes: Int, onClick: () -> Unit): LinearLayout {
        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = glassDrawable(Color.parseColor("#24F43F5E"), 13f, Color.parseColor("#66F43F5E"), 1)
            setPadding(dp(14), dp(11), dp(14), dp(11))
            setOnClickListener {
                bounceView(this)
                onClick()
            }
            addView(makeVectorIcon(iconRes, colRose, 17))
            addView(TextView(this@MainActivity).apply {
                text = label
                typeface = fontMed
                setTextColor(colRose)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setPadding(dp(6), 0, dp(6), 0)
            })
        }
    }

    private fun makeVectorIcon(resId: Int, tint: Int, sizeDp: Int): ImageView =
        ImageView(this).apply {
            val d = getDrawable(resId)?.mutate()
            d?.setTint(tint)
            setImageDrawable(d)
            layoutParams = FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER)
        }

    private fun bounceView(v: View) {
        v.animate().scaleX(0.95f).scaleY(0.95f).setDuration(80).withEndAction {
            v.animate().scaleX(1f).scaleY(1f).setDuration(140).setInterpolator(OvershootInterpolator(1.6f)).start()
        }.start()
    }

    private fun glassDrawable(fill: Int, radiusDp: Float, strokeColor: Int = Color.TRANSPARENT, strokeDp: Int = 0): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(fill)
            if (strokeDp > 0) setStroke(dp(strokeDp), strokeColor)
        }

    private fun gradientDrawable(colors: IntArray, radiusDp: Float): GradientDrawable =
        GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private fun dp(v: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics).toInt()

    // پس‌زمینه اختصاصی با هاله‌های نوری ملایم برای Glassmorphism
    private inner class AmbientGlowBackground(ctx: Context) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(colBgDeep)
            val w = width.toFloat().coerceAtLeast(1f)
            val h = height.toFloat().coerceAtLeast(1f)

            paint.shader = RadialGradient(
                w * 0.85f, h * 0.12f, w * 0.72f,
                intArrayOf(Color.parseColor("#386366F1"), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.85f, h * 0.12f, w * 0.72f, paint)

            paint.shader = RadialGradient(
                w * 0.12f, h * 0.48f, w * 0.65f,
                intArrayOf(Color.parseColor("#2B06B6D4"), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.12f, h * 0.48f, w * 0.65f, paint)

            paint.shader = RadialGradient(
                w * 0.82f, h * 0.88f, w * 0.60f,
                intArrayOf(Color.parseColor("#2410B981"), Color.TRANSPARENT),
                null, Shader.TileMode.CLAMP
            )
            canvas.drawCircle(w * 0.82f, h * 0.88f, w * 0.60f, paint)
        }
    }

    // سوییچ شیشه‌ای سفارشی با انیمیشن روان
    private inner class GlassToggleView(
        ctx: Context,
        initial: Boolean,
        private val onChanged: (Boolean) -> Unit
    ) : FrameLayout(ctx) {
        private var checked = initial
        private val trackW = dp(52)
        private val trackH = dp(28)
        private val thumbSize = dp(22)
        private val thumb: View

        init {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(trackW, trackH)
            thumb = View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
                elevation = dp(3).toFloat()
                layoutParams = LayoutParams(thumbSize, thumbSize, Gravity.CENTER_VERTICAL or Gravity.START).apply {
                    marginStart = dp(3)
                }
            }
            addView(thumb)
            applyState(animate = false)
            setOnClickListener {
                checked = !checked
                applyState(animate = true)
                onChanged(checked)
            }
        }

        private fun applyState(animate: Boolean) {
            background = if (checked) {
                gradientDrawable(intArrayOf(colEmerald, colCyan), 14f)
            } else {
                glassDrawable(Color.parseColor("#2BFFFFFF"), 14f, colGlassBorder, 1)
            }
            val targetX = if (checked) (trackW - thumbSize - dp(6)).toFloat() else 0f
            if (animate) {
                thumb.animate().translationX(targetX).setDuration(200).setInterpolator(OvershootInterpolator(1.2f)).start()
            } else {
                thumb.translationX = targetX
            }
        }
    }
}