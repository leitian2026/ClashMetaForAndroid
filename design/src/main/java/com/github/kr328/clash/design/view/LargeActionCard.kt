package com.github.kr328.clash.design.view

import android.content.Context
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import androidx.annotation.AttrRes
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.databinding.ComponentLargeActionLabelBinding
import com.github.kr328.clash.design.util.*
import com.google.android.material.card.MaterialCardView

class LargeActionCard @JvmOverloads constructor(
    context: Context,
    attributeSet: AttributeSet? = null,
    @AttrRes defStyleAttr: Int = 0
) : MaterialCardView(context, attributeSet, defStyleAttr) {
    private val binding = ComponentLargeActionLabelBinding
        .inflate(context.layoutInflater, this, true)

    var text: CharSequence?
        get() = binding.textView.text
        set(value) {
            binding.textView.text = value
        }

    var subtext: CharSequence?
        get() = binding.subtextView.text
        set(value) {
            binding.subtextView.text = com.github.kr328.clash.design.custom.CheckMark.paint(context, value) // CUSTOM (CUSTOM.md #57): ✓ green, ✗ red
        }

    /** CUSTOM #185: keeps a subtext that changes every second on one line, so the card's height stays. */
    fun setSubtextSingleLine(value: Boolean) {
        if ((binding.subtextView.maxLines == 1) == value) return

        binding.subtextView.isSingleLine = value
        binding.subtextView.ellipsize = if (value) android.text.TextUtils.TruncateAt.END else null
    }

    var icon: Drawable?
        get() = binding.iconView.background
        set(value) {
            binding.iconView.background = value
        }

    /** CUSTOM #180: optional trailing switch, used only by the home country-IP card. */
    fun setEndSwitch(visible: Boolean, checked: Boolean, onChanged: ((Boolean) -> Unit)? = null) {
        binding.endSwitch.setOnCheckedChangeListener(null)
        binding.endSwitch.visibility = if (visible) View.VISIBLE else View.GONE
        binding.endSwitch.isChecked = checked
        binding.endSwitch.setOnCheckedChangeListener(
            if (visible && onChanged != null) android.widget.CompoundButton.OnCheckedChangeListener { _, value ->
                onChanged(value)
            } else null,
        )
    }

    /** CUSTOM #180: optional "clear" text button at the end of the title row; null hides it. */
    fun setClearAction(onClear: (() -> Unit)?) {
        binding.clearView.visibility = if (onClear != null) View.VISIBLE else View.GONE
        binding.clearView.setOnClickListener(onClear?.let { action -> View.OnClickListener { action() } })
        binding.clearView.isClickable = onClear != null
    }

    init {
        context.resolveClickableAttrs(attributeSet, defStyleAttr) {
            isFocusable = focusable(true)
            isClickable = clickable(true)
            foreground = foreground() ?: context.selectableItemBackground
        }

        context.theme.obtainStyledAttributes(
            attributeSet,
            R.styleable.LargeActionCard,
            defStyleAttr,
            0
        ).apply {
            try {
                icon = getDrawable(R.styleable.LargeActionCard_icon)
                text = getString(R.styleable.LargeActionCard_text)
                subtext = getString(R.styleable.LargeActionCard_subtext)
            } finally {
                recycle()
            }
        }

        minimumHeight = context.getPixels(R.dimen.large_action_card_min_height)
        radius = context.getPixels(R.dimen.large_action_card_radius).toFloat()
        elevation = context.getPixels(R.dimen.large_action_card_elevation).toFloat()
        setCardBackgroundColor(context.resolveThemedColor(com.google.android.material.R.attr.colorSurface))
    }
}