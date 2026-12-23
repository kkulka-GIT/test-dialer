package com.example.testdialer.ui

import android.content.Context
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.testdialer.R

/** Keep all three actions readable when the platform dialog bar would clip stacked buttons. */
internal fun planPreviewView(
    context: Context,
    summary: String,
    prepare: () -> Unit,
    save: () -> Unit,
    cancel: () -> Unit,
    saveLabel: Int = R.string.plan_save,
): View {
    val config = context.resources.configuration
    val palette = UiPalette(context)
    fun dp(value: Int) = (value * context.resources.displayMetrics.density).toInt()
    val content = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(12))
    }
    val description = TextView(context).apply {
        text = summary
        textSize = 16f
        setTextColor(palette.textPrimary)
        setPadding(dp(4), 0, dp(4), dp(8))
    }
    // With little vertical space let the actions scroll with the text.
    val scrollAll = config.screenHeightDp < 480 || config.fontScale >= 1.8f
    if (scrollAll) content.addView(description) else {
        content.addView(ScrollView(context).apply { addView(description) },
            LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT, 1f))
    }

    fun action(buttonId: Int, label: Int, click: () -> Unit) {
        content.addView(Button(context).apply {
            id = buttonId
            setText(label)
            isAllCaps = false
            setSingleLine(false)
            minHeight = dp(48)
            setOnClickListener { click() }
            if (id == R.id.plan_prepare) {
                backgroundTintList = android.content.res.ColorStateList.valueOf(palette.accent)
                setTextColor(palette.onAccent)
            }
        }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(6) })
    }
    action(R.id.plan_prepare, R.string.plan_prepare, prepare)
    action(R.id.plan_save, saveLabel, save)
    action(R.id.plan_cancel, R.string.plan_cancel, cancel)
    return if (scrollAll) ScrollView(context).apply { addView(content) } else content
}
