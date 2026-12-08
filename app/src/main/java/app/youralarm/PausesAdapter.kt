package app.youralarm

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.youralarm.data.PauseWithAlarms
import app.youralarm.databinding.ItemPauseBinding
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

class PausesAdapter(
    private val onEdit: (PauseWithAlarms) -> Unit,
    private val onDelete: (PauseWithAlarms) -> Unit
) : ListAdapter<PauseWithAlarms, PausesAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemPauseBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val dtf = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT)
        
        holder.binding.textPauseDates.text = holder.itemView.context.getString(
            R.string.paused_from_to,
            item.pause.startDate.format(dtf),
            item.pause.endDate.format(dtf)
        )
        
        holder.binding.textPauseAlarms.text = if (item.alarms.isEmpty()) {
            holder.itemView.context.getString(R.string.no_alarms)
        } else {
            item.alarms.joinToString(", ") { it.name.ifBlank { holder.itemView.context.getString(R.string.default_alarm_name) } }
        }
        
        holder.binding.btnEditPause.setOnClickListener { onEdit(item) }
        holder.binding.btnDeletePause.setOnClickListener { onDelete(item) }
    }

    class ViewHolder(val binding: ItemPauseBinding) : RecyclerView.ViewHolder(binding.root)

    private class DiffCallback : DiffUtil.ItemCallback<PauseWithAlarms>() {
        override fun areItemsTheSame(oldItem: PauseWithAlarms, newItem: PauseWithAlarms): Boolean =
            oldItem.pause.id == newItem.pause.id

        override fun areContentsTheSame(oldItem: PauseWithAlarms, newItem: PauseWithAlarms): Boolean =
            oldItem == newItem
    }
}
