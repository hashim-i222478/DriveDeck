package com.drivedeck.ui.overlays

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import com.drivedeck.ui.anim.UiAnimator
import androidx.core.content.ContextCompat
import com.drivedeck.R
import com.drivedeck.databinding.DialogThemedInputBinding
import com.drivedeck.databinding.DialogThemedListBinding
import com.drivedeck.databinding.ItemThemedDialogOptionBinding
import com.drivedeck.storage.PrefsStore

data class ThemedDialogOption(
    val title: String,
    val subtitle: String? = null,
    val isSelected: Boolean = false
)

/**
 * Custom theme-aware modal dialogs matching Classic (Dark/Light) and Volt Drive.
 * Replaces all stock Android AlertDialogs with smooth animated DriveDeck cards.
 */
object ThemedDialogHelper {

    fun showOptionList(
        context: Context,
        title: String,
        subtitle: String? = null,
        options: List<ThemedDialogOption>,
        onSelected: (Int) -> Unit
    ) {
        val isVolt = PrefsStore(context).isVoltThemeEnabled()
        val binding = DialogThemedListBinding.inflate(LayoutInflater.from(context))
        val dialog = createFullScreenDialog(context, binding.root)

        binding.tvDialogTitle.text = title
        if (!subtitle.isNullOrBlank()) {
            binding.tvDialogSubtitle.visibility = View.VISIBLE
            binding.tvDialogSubtitle.text = subtitle
        }

        if (isVolt) {
            binding.themedDialogCard.setBackgroundResource(R.drawable.bg_volt_card)
            binding.btnDialogCancel.setBackgroundResource(R.drawable.bg_volt_pill_btn)
        } else {
            binding.themedDialogCard.setBackgroundResource(R.drawable.bg_panel_card)
            binding.btnDialogCancel.setBackgroundResource(R.drawable.bg_inner_card)
        }

        val accentColor = if (isVolt) {
            Color.parseColor("#D4FF3F")
        } else {
            ContextCompat.getColor(context, R.color.accent_blue)
        }

        val inflater = LayoutInflater.from(context)
        options.forEachIndexed { index, opt ->
            val item = ItemThemedDialogOptionBinding.inflate(
                inflater,
                binding.dialogOptionsContainer,
                false
            )
            item.tvOptionTitle.text = opt.title
            if (!opt.subtitle.isNullOrBlank()) {
                item.tvOptionSubtitle.visibility = View.VISIBLE
                item.tvOptionSubtitle.text = opt.subtitle
            }
            if (isVolt) {
                item.dialogOptionRoot.setBackgroundResource(R.drawable.bg_app_tile_volt)
            } else {
                item.dialogOptionRoot.setBackgroundResource(R.drawable.bg_app_tile_classic)
            }
            item.dialogOptionRoot.isSelected = opt.isSelected
            if (opt.isSelected) {
                item.tvOptionCheck.visibility = View.VISIBLE
                item.tvOptionCheck.setTextColor(accentColor)
            }
            item.dialogOptionRoot.setOnClickListener {
                dialog.dismiss()
                onSelected(index)
            }
            binding.dialogOptionsContainer.addView(item.root)
        }

        binding.btnDialogCancel.setOnClickListener { dialog.dismiss() }
        binding.themedDialogScrim.setOnClickListener { dialog.dismiss() }

        dialog.show()
        animateCardIn(binding.themedDialogCard)
    }

    fun showTextInput(
        context: Context,
        title: String,
        message: String,
        hint: String,
        initialValue: String,
        confirmLabel: String = "Save",
        onConfirm: (String) -> Unit
    ) {
        val isVolt = PrefsStore(context).isVoltThemeEnabled()
        val binding = DialogThemedInputBinding.inflate(LayoutInflater.from(context))
        val dialog = createFullScreenDialog(context, binding.root)

        binding.tvInputTitle.text = title
        binding.tvInputMessage.text = message
        binding.etDialogInput.hint = hint
        binding.etDialogInput.setText(initialValue)
        binding.etDialogInput.setSelection(initialValue.length)
        binding.btnInputConfirm.text = confirmLabel

        if (isVolt) {
            binding.themedInputCard.setBackgroundResource(R.drawable.bg_volt_card)
            binding.etDialogInput.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            binding.btnInputCancel.setBackgroundResource(R.drawable.bg_volt_pill_btn)
            binding.btnInputConfirm.setBackgroundResource(R.drawable.bg_search_start_volt)
            binding.btnInputConfirm.setTextColor(Color.parseColor("#090B0E"))
        } else {
            binding.themedInputCard.setBackgroundResource(R.drawable.bg_panel_card)
            binding.etDialogInput.setBackgroundResource(R.drawable.bg_inner_card)
            binding.btnInputCancel.setBackgroundResource(R.drawable.bg_inner_card)
            binding.btnInputConfirm.setBackgroundResource(R.drawable.bg_search_start_classic)
            binding.btnInputConfirm.setTextColor(ContextCompat.getColor(context, R.color.on_accent))
        }

        binding.btnInputCancel.setOnClickListener { dialog.dismiss() }
        binding.themedInputScrim.setOnClickListener { dialog.dismiss() }
        binding.btnInputConfirm.setOnClickListener {
            val text = binding.etDialogInput.text?.toString().orEmpty()
            dialog.dismiss()
            onConfirm(text)
        }

        dialog.show()
        animateCardIn(binding.themedInputCard)
    }

    private fun createFullScreenDialog(context: Context, root: View): Dialog {
        return Dialog(context).apply {
            requestWindowFeature(Window.FEATURE_NO_TITLE)
            setContentView(root)
            window?.apply {
                setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
                setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            }
        }
    }

    private fun animateCardIn(card: View) {
        val density = card.resources.displayMetrics.density
        card.alpha = 0f
        card.scaleX = 0.93f
        card.scaleY = 0.93f
        card.translationY = 18f * density
        UiAnimator.animateView(card)
            .alpha(1f)
            .scaleX(1f)
            .scaleY(1f)
            .translationY(0f)
            .setDuration(220L)
            .setInterpolator(DecelerateInterpolator(1.6f))
            .start()
    }
}
