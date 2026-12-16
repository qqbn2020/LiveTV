package com.livetv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView

import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.Store
import com.livetv.model.Channel
import com.livetv.ui.LogoLoader

class ChannelAdapter(private val listener: Listener) : RecyclerView.Adapter<ChannelAdapter.Holder>() {

    interface Listener {
        fun onChannelClick(position: Int)

        fun onChannelLongClick(position: Int)
    }

    private val items: MutableList<Channel> = ArrayList()
    private var selected = -1

    fun setItems(channels: List<Channel>, selected: Int) {
        items.clear()
        items.addAll(channels)
        this.selected = selected
        notifyDataSetChanged()
    }

    fun setSelected(selected: Int) {
        this.selected = selected
        notifyDataSetChanged()
    }

    fun refresh() {
        notifyDataSetChanged()
    }

    fun get(position: Int): Channel {
        return items[position]
    }

    fun size(): Int {
        return items.size
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val channel = items[position]
        LogoLoader.load(holder.logo, channel.logo, channel.ua)
        holder.number.text = channel.number
        holder.name.text = channel.name
        val program = channel.now()
        holder.program.text = program?.title ?: ""
        holder.lines.text = if (channel.urls.size > 1) "${channel.urls.size}线" else ""
        holder.favorite.visibility =
            if (Store.isFavorite(holder.itemView.context, channel)) View.VISIBLE else View.GONE
        holder.itemView.isSelected = position == selected
        val index = position
        holder.itemView.setOnClickListener { listener.onChannelClick(index) }
        holder.itemView.setOnLongClickListener {
            listener.onChannelLongClick(index)
            true
        }
    }

    override fun getItemCount(): Int {
        return items.size
    }

    class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        val number: TextView = itemView.findViewById(R.id.ch_number)
        val name: TextView = itemView.findViewById(R.id.ch_name)
        val program: TextView = itemView.findViewById(R.id.ch_program)
        val lines: TextView = itemView.findViewById(R.id.ch_lines)
        val logo: ImageView = itemView.findViewById(R.id.ch_logo)
        val favorite: TextView = itemView.findViewById(R.id.ch_fav)
    }
}
