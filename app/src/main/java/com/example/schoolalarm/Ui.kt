package com.example.schoolalarm

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Small view builders and the colours of the app (inspired by Pronote's green and white look). */
class Ui(private val ctx: Context) {
    val bg = 0xFFF1F5F4.toInt()
    val ink = 0xFF16221F.toInt()
    val muted = 0xFF66756F.toInt()
    val green = 0xFF12A27F.toInt()
    val greenDark = 0xFF0C7A5F.toInt()
    val greenSoft = 0xFFE0F4EE.toInt()
    val chipBg = 0xFFE7EDEB.toInt()
    val line = 0xFFE5EBE9.toInt()

    fun dp(v: Int) = (v * ctx.resources.displayMetrics.density).toInt()

    fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    fun lp(w: Int = ViewGroup.LayoutParams.MATCH_PARENT, h: Int = ViewGroup.LayoutParams.WRAP_CONTENT, top: Int = 0) =
        LinearLayout.LayoutParams(w, h).apply { topMargin = dp(top) }

    fun weight(left: Int = 0, right: Int = 0) =
        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { setMargins(dp(left), 0, dp(right), 0) }

    fun wrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    fun text(t: String, size: Float = 15f, color: Int = ink, bold: Boolean = false) = TextView(ctx).apply {
        text = t
        textSize = size
        setTextColor(color)
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    fun card(parent: LinearLayout, fill: Drawable? = null): LinearLayout {
        val c = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = fill ?: rounded(Color.WHITE, 18)
            elevation = dp(1).toFloat()
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }
        parent.addView(c, lp(top = 12))
        return c
    }

    fun button(label: String, filled: Boolean = false, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 15f
        gravity = Gravity.CENTER
        setTextColor(if (filled) Color.WHITE else greenDark)
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(if (filled) green else greenSoft, 14)
        setPadding(dp(12), dp(13), dp(12), dp(13))
        setOnClickListener { onClick() }
    }

    fun smallChip(label: String, onClick: () -> Unit) = TextView(ctx).apply {
        text = label
        textSize = 13f
        setTextColor(greenDark)
        setTypeface(typeface, Typeface.BOLD)
        background = rounded(greenSoft, 12)
        setPadding(dp(12), dp(7), dp(12), dp(7))
        setOnClickListener { onClick() }
    }

    fun chips(row: LinearLayout, labels: List<String>, selected: Int, onPick: (Int) -> Unit) {
        row.removeAllViews()
        labels.forEachIndexed { i, label ->
            val sel = i == selected
            val chip = TextView(ctx).apply {
                text = label
                textSize = 14f
                gravity = Gravity.CENTER
                setTextColor(if (sel) Color.WHITE else ink)
                if (sel) setTypeface(typeface, Typeface.BOLD)
                background = rounded(if (sel) green else chipBg, 20)
                setPadding(dp(6), dp(10), dp(6), dp(10))
                setOnClickListener { onPick(i) }
            }
            row.addView(chip, weight(3, 3))
        }
    }

    fun numberField(hint: String, value: String) = EditText(ctx).apply {
        this.hint = hint
        setText(value)
        inputType = InputType.TYPE_CLASS_NUMBER
        textSize = 15f
    }
}
