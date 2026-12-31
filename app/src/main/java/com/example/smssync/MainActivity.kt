package com.example.smssync
import android.Manifest
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
class MainActivity : ComponentActivity() {
    private var pulseAnimator: ValueAnimator? = null
    private val permLauncher = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val ok = grants[Manifest.permission.RECEIVE_SMS] == true && grants[Manifest.permission.SEND_SMS] == true
        if (!ok) Toast.makeText(this, "SMS permission required", Toast.LENGTH_SHORT).show()
    }
    private fun createShieldIconDrawable(): Drawable = object : Drawable() {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D212C"); style = Paint.Style.FILL }
        private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#B79A05"); style = Paint.Style.STROKE; strokeWidth = 5f }
        private val arrowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#F3E5AB"); style = Paint.Style.STROKE; strokeWidth = 5.5f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        override fun draw(canvas: Canvas) {
            val b = bounds
            val cx = b.exactCenterX(); val cy = b.exactCenterY()
            val r = minOf(b.width(), b.height()) * 0.44f
            canvas.drawCircle(cx, cy, r, bgPaint)
            canvas.drawCircle(cx, cy, r, borderPaint)
            val p = Path().apply {
                moveTo(cx - r * 0.35f, cy - r * 0.12f)
                lineTo(cx + r * 0.35f, cy - r * 0.12f)
                lineTo(cx + r * 0.12f, cy - r * 0.36f)
                moveTo(cx + r * 0.35f, cy - r * 0.12f)
                lineTo(cx + r * 0.12f, cy + r * 0.12f)
                moveTo(cx + r * 0.35f, cy + r * 0.28f)
                lineTo(cx - r * 0.35f, cy + r * 0.28f)
            }
            canvas.drawPath(p, arrowPaint)
        }
        override fun setAlpha(alpha: Int) { bgPaint.alpha = alpha; borderPaint.alpha = alpha; arrowPaint.alpha = alpha }
        override fun setColorFilter(colorFilter: android.graphics.ColorFilter?) {}
        override fun getOpacity(): Int = android.graphics.PixelFormat.TRANSLUCENT
    }
    private fun cardBg(): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor("#141821")); cornerRadius = 34f; setStroke(2, Color.parseColor("#87782a"))
    }
    private fun inputBg(focused: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor("#0C0F16")); cornerRadius = 24f
        setStroke(if (focused) 3 else 2, Color.parseColor(if (focused) "#B79A05" else "#2E3545"))
    }
    private fun badgeBg(active: Boolean): GradientDrawable = GradientDrawable().apply {
        setColor(Color.parseColor(if (active) "#232A18" else "#1E222B")); cornerRadius = 999f
        setStroke(2, Color.parseColor(if (active) "#B4B82B" else "#4B5563"))
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("sms_cfg", MODE_PRIVATE)
        val scroll = ScrollView(this).apply { setBackgroundColor(Color.parseColor("#090B10")); isFillViewport = true }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(40, 64, 40, 56) }
        val heroRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = 32 }
        }
        val iconBox = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(148, 148).apply { marginEnd = 24 }
        }
        val ivIcon = ImageView(this).apply {
            setImageDrawable(createShieldIconDrawable()); layoutParams = FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)
        }
        iconBox.addView(ivIcon)
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f) }
        val tvTitle = TextView(this).apply { text = "PulseSync"; textSize = 28f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#F7E9B0")) }
        val tvSub = TextView(this).apply { text = "Direct SMS Relay"; textSize = 14f; setTextColor(Color.parseColor("#9AA4B2")) }
        val tvBadge = TextView(this).apply {
            val active = prefs.getBoolean("enabled", false)
            text = if (active) "? ACTIVE" else "	 STANDBY"; textSize = 12f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor(if (active) "#D9DF4E" else "#9AA4B2"))
            background = badgeBg(active); setPadding(24, 10, 24, 10)
            layoutParams = LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = 12 }
        }
        titleCol.addView(tvTitle); titleCol.addView(tvSub); titleCol.addView(tvBadge)
        heroRow.addView(iconBox); heroRow.addView(titleCol)
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; background = cardBg(); setPadding(32, 34, 32, 34)
            alpha = 0f; translationY = 48f
        }
        fun mkField(hintText: String, value: String, isPhone: Boolean): EditText = EditText(this).apply {
            hint = hintText; setText(value); background = inputBg(false)
            setTextColor(Color.WHITE); setHintTextColor(Color.parseColor("#6B7280")); setPadding(28, 26, 28, 26); textSize = 16f
            if (isPhone) inputType = InputType.TYPE_CLASS_PHONE
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = 20 }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = inputBg(hasFocus)
                v.animate().scaleX(if (hasFocus) 1.015f else 1f).scaleY(if (hasFocus) 1.015f else 1f).setDuration(160).start()
            }
        }
        val etPhone = mkField("Target phone (e.g. 0912...)", prefs.getString("target_phone", "").orEmpty(), true)
        val etKeyword = mkField("Filter keyword (optional)", prefs.getString("keyword", "").orEmpty(), false)
        val swRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            background = inputBg(false); setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = 28 }
        }
        val tvSwLabel = TextView(this).apply {
            text = "Auto Forward SMS"; textSize = 16f; setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#F3E5AB")); layoutParams = LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)
        }
        val swEnabled = Switch(this).apply { isChecked = prefs.getBoolean("enabled", false) }
        swRow.addView(tvSwLabel); swRow.addView(swEnabled)
        val btnSave = Button(this).apply {
            text = "SAVE TARGET"; textSize = 16f; setTypeface(typeface, Typeface.BOLD); setTextColor(Color.parseColor("#090B10"))
            gravity = Gravity.CENTER; background = GradientDrawable().apply { setColor(Color.parseColor("#B79A05")); cornerRadius = 26f }
            layoutParams = LinearLayout.LayoutParams(MATCH_PARENT, 130)
        }
        card.addView(etPhone); card.addView(etKeyword); card.addView(swRow); card.addView(btnSave)
        root.addView(heroRow); root.addView(card); scroll.addView(root); setContentView(scroll)
        card.animate().alpha(1f).translationY(0f).setDuration(520).setInterpolator(OvershootInterpolator(0.9f)).start()
        fun startPulse(active: Boolean) {
            pulseAnimator?.cancel()
            pulseAnimator = ValueAnimator.ofFloat(1f, if (active) 1.09f else 1.03f).apply {
                duration = if (active) 950L else 1800L; repeatMode = ValueAnimator.REVERSE; repeatCount = ValueAnimator.INFINITE
                interpolator = AccelerateDecelerateInterpolator()
                addUpdateListener { a -> val s = a.animatedValue as Float; iconBox.scaleX = s; iconBox.scaleY = s }
                start()
            }
        }
        startPulse(swEnabled.isChecked)
        swEnabled.setOnCheckedChangeListener { _, checked ->
            tvBadge.text = if (checked) "? ACTIVE" else "	 STANDBY"
            tvBadge.setTextColor(Color.parseColor(if (checked) "#D9DF4E" else "#9AA4B2"))
            tvBadge.background = badgeBg(checked); startPulse(checked)
        }
        btnSave.setOnClickListener { v ->
            val phone = etPhone.text.toString().trim()
            if (phone.length < 8) { Toast.makeText(this, "Enter valid phone", Toast.LENGTH_SHORT).show(); return@setOnClickListener }
            val set = AnimatorSet().apply {
                playTogether(ObjectAnimator.ofFloat(v, View.SCALE_X, 1f, 0.94f, 1f), ObjectAnimator.ofFloat(v, View.SCALE_Y, 1f, 0.94f, 1f))
                duration = 220
            }
            set.start()
            prefs.edit().putString("target_phone", phone).putString("keyword", etKeyword.text.toString().trim()).putBoolean("enabled", swEnabled.isChecked).apply()
            Toast.makeText(this, "Saved: $phone", Toast.LENGTH_SHORT).show()
        }
        val needed = listOf(Manifest.permission.RECEIVE_SMS, Manifest.permission.SEND_SMS).filter { ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED }
        if (needed.isNotEmpty()) permLauncher.launch(needed.toTypedArray())
    }
    override fun onDestroy() { pulseAnimator?.cancel(); super.onDestroy() }
}
