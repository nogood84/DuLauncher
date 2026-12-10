package com.sl6.launcher.ui

import com.sl6.launcher.R

import android.app.Activity
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object C {
    // v1.0.1: brighter "digital" palette over [DigitalBackground]; surfaces are translucent so the glow shows through.
    val BG = Color.parseColor("#0E1B34")
    val DOCK = Color.parseColor("#D90A1329")
    val CARD = Color.parseColor("#B3182848")
    val TILE = Color.parseColor("#CC1E3052")
    val WELL = Color.parseColor("#80102040")
    val TRACK = Color.parseColor("#2C3E62")
    val CHIP = Color.parseColor("#E61F3560")
    val TEXT = Color.parseColor("#F2F6FC")
    val MUTED = Color.parseColor("#A9B8D0")
    val FAINT = Color.parseColor("#62759A")
    val AMBER = Color.parseColor("#FFB53D")
    val DANGER = Color.parseColor("#FF6B5E")
}

/**
 * Every screen is laid out on a 1920x1080 "design dp" canvas, the same pixel grid as the
 * HTML prototype. The density is overridden so 1920 dp spans the real screen width.
 */
open class ScaledActivity : Activity() {
    override fun attachBaseContext(newBase: Context) {
        val wm = newBase.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val real = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(real)
        val w = max(real.widthPixels, real.heightPixels).toFloat()
        val h = min(real.widthPixels, real.heightPixels).toFloat()
        val density = min(w / 1920f, h / 1080f)
        val cfg = Configuration(newBase.resources.configuration)
        cfg.densityDpi = max(60, (density * 160f).roundToInt())
        cfg.fontScale = 1f
        super.attachBaseContext(newBase.createConfigurationContext(cfg))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.decorView.setBackgroundColor(C.BG)
    }

    fun applySystemBars() {
        val hide = Prefs(this).hideSystemBars
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            val c = window.insetsController ?: return
            if (hide) {
                c.hide(WindowInsets.Type.systemBars())
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            } else c.show(WindowInsets.Type.systemBars())
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = if (hide)
                (View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                    View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION)
            else 0
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()
fun Context.dpf(v: Number): Float = v.toFloat() * resources.displayMetrics.density

fun Context.round(color: Int, radiusDp: Number): GradientDrawable =
    GradientDrawable().apply { setColor(color); cornerRadius = dpf(radiusDp) }

object Fonts {
    private var inter: Typeface? = null
    private var grotesk: Typeface? = null
    fun inter(c: Context): Typeface = inter ?: c.resources.getFont(R.font.inter).also { inter = it }
    fun grotesk(c: Context): Typeface = grotesk ?: c.resources.getFont(R.font.space_grotesk).also { grotesk = it }
}

/** TextView with design size (dp-equivalent), weight and family. */
fun Context.text(
    s: CharSequence = "", size: Number = 18, color: Int = C.TEXT, weight: Int = 400,
    display: Boolean = false, gravity: Int = Gravity.START or Gravity.CENTER_VERTICAL,
): TextView = TextView(this).apply {
    text = s
    setTextSize(TypedValue.COMPLEX_UNIT_PX, dpf(size))
    setTextColor(color)
    typeface = if (display) Fonts.grotesk(context) else Fonts.inter(context)
    fontVariationSettings = "'wght' $weight"
    includeFontPadding = false
    this.gravity = gravity
}

fun Context.icon(res: Int, sizeDp: Number, tint: Int = C.TEXT): ImageView = ImageView(this).apply {
    setImageResource(res)
    imageTintList = ColorStateList.valueOf(tint)
    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    scaleType = ImageView.ScaleType.FIT_CENTER
}

fun Context.hbox(gapDp: Number = 0, gravity: Int = Gravity.CENTER_VERTICAL): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL; this.gravity = gravity
        if (gapDp.toFloat() > 0) { showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE; dividerDrawable = spacer(gapDp, 0) }
    }

fun Context.vbox(gapDp: Number = 0, gravity: Int = Gravity.START): LinearLayout =
    LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL; this.gravity = gravity
        if (gapDp.toFloat() > 0) { showDividers = LinearLayout.SHOW_DIVIDER_MIDDLE; dividerDrawable = spacer(0, gapDp) }
    }

private fun Context.spacer(w: Number, h: Number) = GradientDrawable().apply {
    setColor(Color.TRANSPARENT); setSize(dp(w), dp(h))
}

fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)
const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

fun flp(w: Int, h: Int, gravity: Int) = FrameLayout.LayoutParams(w, h, gravity)

/** Pressable square/rounded button with a centred icon or label. */
fun Context.pressable(v: View, bg: Int, radiusDp: Number, onClick: () -> Unit): FrameLayout =
    FrameLayout(this).apply {
        background = round(bg, radiusDp)
        foreground = context.getDrawable(android.R.drawable.list_selector_background)
        isClickable = true; isFocusable = true
        setOnClickListener { onClick() }
        addView(v, flp(WRAP, WRAP, Gravity.CENTER))
    }
