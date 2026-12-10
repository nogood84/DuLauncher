package com.sl6.launcher.ui

import com.sl6.launcher.R

import android.content.Intent
import android.content.pm.ResolveInfo
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView

class AppsActivity : ScaledActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = vbox(24).apply { setPadding(dp(40), dp(28), dp(40), dp(28)) }
        root.addView(topBar(this, "Tất cả ứng dụng") { finish() }, lp(MATCH, dp(64)))

        val pm = packageManager
        val apps: List<ResolveInfo> = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0,
        ).filter { it.activityInfo.packageName != packageName }
            .sortedBy { it.loadLabel(pm).toString().lowercase() }

        val cols = 8
        val grid = GridLayout(this).apply { columnCount = cols }
        val cell = (1920 - 80) / cols
        for (ri in apps) {
            val pkg = ri.activityInfo.packageName
            val item = vbox(10, Gravity.CENTER_HORIZONTAL).apply {
                setPadding(dp(8), dp(16), dp(8), dp(16))
                background = round(android.graphics.Color.TRANSPARENT, 20)
                foreground = getDrawable(android.R.drawable.list_selector_background)
                isClickable = true
                setOnClickListener {
                    Launch.start(this@AppsActivity, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                        .setClassName(pkg, ri.activityInfo.name).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
                }
                setOnLongClickListener { Launch.appInfo(this@AppsActivity, pkg); true }
            }
            item.addView(ImageView(this).apply { setImageDrawable(ri.loadIcon(pm)) }, lp(dp(96), dp(96)))
            item.addView(text(ri.loadLabel(pm), 18, gravity = Gravity.CENTER).apply {
                maxLines = 2; ellipsize = TextUtils.TruncateAt.END
            }, lp(MATCH, WRAP))
            grid.addView(item, GridLayout.LayoutParams().apply { width = dp(cell); height = WRAP })
        }
        root.addView(ScrollView(this).apply { addView(grid); isVerticalScrollBarEnabled = false }, lp(MATCH, 0, 1f))
        setContentView(root)
    }

    override fun onResume() { super.onResume(); applySystemBars() }
}

fun ScaledActivity.topBar(ctx: ScaledActivity, title: String, onBack: () -> Unit): View {
    val row = ctx.hbox(20)
    row.addView(ctx.pressable(ctx.icon(R.drawable.ic_back, 32), C.CARD, 18, onBack).apply { contentDescription = "Quay lại" },
        LinearLayout.LayoutParams(ctx.dp(64), ctx.dp(64)))
    row.addView(ctx.text(title, 34, weight = 600, display = true))
    return row
}
