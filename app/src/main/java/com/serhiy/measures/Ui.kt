package com.serhiy.measures

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.InputType
import com.google.android.material.R as MR
import com.google.android.material.color.MaterialColors
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

fun Context.themeColor(attr: Int, fallback: Int = Color.GRAY) = MaterialColors.getColor(this, attr, fallback)

fun roundBg(color: Int, radius: Float) = GradientDrawable().apply { setColor(color); cornerRadius = radius }

/** Material outlined text field + its edit text. */
fun Context.outlinedField(label: String, init: String = "", type: Int = InputType.TYPE_CLASS_TEXT): Pair<TextInputLayout, TextInputEditText> {
    val til = TextInputLayout(this, null, MR.attr.textInputOutlinedStyle)
    til.hint = label
    val et = TextInputEditText(til.context)
    et.inputType = type
    et.setText(init)
    et.setSelection(init.length)
    til.addView(et)
    return til to et
}
