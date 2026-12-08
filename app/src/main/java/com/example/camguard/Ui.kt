package com.example.camguard

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView

/** 다크 테마 공용 색상과 화면 부품 (홈·마법사 공용) */
class Ui(private val ctx: Context) {
    companion object {
        val bg = Color.parseColor("#0F172A")
        val cardBg = Color.parseColor("#1E293B")
        val textMain = Color.parseColor("#F1F5F9")
        val textSub = Color.parseColor("#94A3B8")
        val green = Color.parseColor("#22C55E")
        val red = Color.parseColor("#EF4444")
        val gray = Color.parseColor("#475569")
        val blue = Color.parseColor("#3B82F6")
        val amber = Color.parseColor("#F59E0B")
        val slate = Color.parseColor("#334155")
    }

    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun round(color: Int, radiusDp: Int, stroke: Int? = null) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != null) setStroke(dp(1), stroke)
    }

    fun dot(color: Int, sizeDp: Int) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
        setStroke(dp(if (sizeDp > 14) 3 else 2), if (color == Color.WHITE) red else Color.WHITE)
        setSize(dp(sizeDp), dp(sizeDp))
    }

    fun text(s: String, size: Float, color: Int = textMain, bold: Boolean = false) = TextView(ctx).apply {
        text = s
        textSize = size
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    fun card(title: String, vararg children: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(12), dp(16), dp(12))
        background = round(cardBg, 14)
        addView(text(title, 12f, textSub, bold = true).apply { setPadding(0, 0, 0, dp(6)) })
        children.forEach { addView(it) }
    }

    fun row(a: View, b: View) = LinearLayout(ctx).apply {
        orientation = LinearLayout.HORIZONTAL
        addView(a, LinearLayout.LayoutParams(0, dp(52), 1f).apply { marginEnd = dp(8) })
        addView(b, LinearLayout.LayoutParams(0, dp(52), 1f))
    }

    fun pill(label: String, fill: Int, fg: Int, stroke: Int? = null, onClick: () -> Unit) =
        Button(ctx).apply {
            text = label
            isAllCaps = false
            textSize = 15f
            setTextColor(fg)
            typeface = Typeface.DEFAULT_BOLD
            background = round(fill, 14, stroke)
            stateListAnimator = null
            minHeight = dp(52)
            setOnClickListener { onClick() }
        }

    fun spaced() = LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(12) }
}
