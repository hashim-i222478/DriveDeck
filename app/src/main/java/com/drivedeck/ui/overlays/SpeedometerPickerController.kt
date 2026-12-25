package com.drivedeck.ui.overlays

import android.content.Context
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import com.drivedeck.ui.anim.UiAnimator
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.drivedeck.R
import com.drivedeck.databinding.OverlaySpeedometerPickerBinding
import com.drivedeck.ui.views.SpeedometerStyle
import com.drivedeck.ui.views.SpeedometerView

/**
 * 4-column visual preview picker letting the driver choose between all 7 speedometer styles.
 * Triggered via long-press on the dashboard speedometer or from DriveDeck Settings.
 */
class SpeedometerPickerController(
    private val context: Context,
    private val getCurrentStyle: () -> SpeedometerStyle,
    private val onStyleSelected: (SpeedometerStyle) -> Unit,
    private val onClose: () -> Unit
) {
    fun createView(parent: ViewGroup): View {
        val binding = OverlaySpeedometerPickerBinding.inflate(
            LayoutInflater.from(context),
            parent,
            false
        )
        binding.btnCloseSpeedoPicker.setOnClickListener { onClose() }

        val active = getCurrentStyle()
        binding.rvSpeedoStyles.layoutManager = GridLayoutManager(context, 4)
        binding.rvSpeedoStyles.adapter = StyleAdapter(
            styles = SpeedometerStyle.entries,
            activeStyle = active,
            onPick = { chosen -> onStyleSelected(chosen) }
        )

        return binding.root
    }

    private class StyleAdapter(
        private val styles: List<SpeedometerStyle>,
        private val activeStyle: SpeedometerStyle,
        private val onPick: (SpeedometerStyle) -> Unit
    ) : RecyclerView.Adapter<StyleAdapter.Holder>() {

        private val enterInterpolator = DecelerateInterpolator(1.6f)
        private val animatedPositions = HashSet<Int>(8)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.item_speedometer_style, parent, false)
            return Holder(view)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val style = styles[position]
            holder.title.text = "${position + 1} · ${style.title}"
            holder.desc.text = style.description
            holder.card.isSelected = style == activeStyle
            holder.preview.setStyle(style)
            // Show realistic 78 km/h preview with 60 limit marker (Limit focus highlights the over-limit alert)
            holder.preview.setPreviewSpeed(
                speedKmh = 78,
                limitKmh = 60,
                isOverLimit = style == SpeedometerStyle.LIMIT_FOCUS,
                roadName = "Kashmir Highway"
            )
            holder.card.setOnClickListener { onPick(style) }

            if (animatedPositions.add(position)) {
                val density = holder.card.resources.displayMetrics.density
                holder.card.alpha = 0f
                holder.card.translationY = 16f * density
                holder.card.scaleX = 0.95f
                holder.card.scaleY = 0.95f
                UiAnimator.animateView(holder.card)
                    .alpha(1f)
                    .translationY(0f)
                    .scaleX(1f)
                    .scaleY(1f)
                    .setStartDelay(position * 28L)
                    .setDuration(240L)
                    .setInterpolator(enterInterpolator)
                    .start()
            }
        }

        override fun getItemCount(): Int = styles.size

        class Holder(view: View) : RecyclerView.ViewHolder(view) {
            val card: View = view.findViewById(R.id.cardSpeedoOption)
            val title: TextView = view.findViewById(R.id.tvStyleTitle)
            val desc: TextView = view.findViewById(R.id.tvStyleDesc)
            val preview: SpeedometerView = view.findViewById(R.id.previewSpeedometer)
        }
    }
}
