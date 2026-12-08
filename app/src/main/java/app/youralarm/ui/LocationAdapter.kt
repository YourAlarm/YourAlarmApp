package app.youralarm.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import app.youralarm.data.ConfiguredLocation
import app.youralarm.databinding.ItemConfiguredLocationBinding

class LocationAdapter(private val onDelete: (ConfiguredLocation) -> Unit) :
    ListAdapter<ConfiguredLocation, LocationAdapter.ViewHolder>(DiffCallback()) {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemConfiguredLocationBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val location = getItem(position)
        holder.binding.textLocationName.text = location.getLocalizedDisplayName()
        holder.binding.btnDeleteLocation.setOnClickListener {
            onDelete(location)
        }
    }

    class ViewHolder(val binding: ItemConfiguredLocationBinding) : RecyclerView.ViewHolder(binding.root)

    class DiffCallback : DiffUtil.ItemCallback<ConfiguredLocation>() {
        override fun areItemsTheSame(oldItem: ConfiguredLocation, newItem: ConfiguredLocation): Boolean {
            return if (oldItem.id != 0L && newItem.id != 0L) {
                oldItem.id == newItem.id
            } else {
                oldItem.countryCode == newItem.countryCode && oldItem.regionCode == newItem.regionCode
            }
        }

        override fun areContentsTheSame(oldItem: ConfiguredLocation, newItem: ConfiguredLocation): Boolean {
            return oldItem == newItem
        }
    }
}
