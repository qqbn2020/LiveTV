package com.livetv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.model.LiveSource

class SourceAdapter(private val listener: Listener) : RecyclerView.Adapter<SourceAdapter.Holder>() {

    interface Listener {
        fun onSourceClick(position: Int)

        fun onSourceLongClick(position: Int)
    }

    private val items: MutableList<LiveSource> = ArrayList()
    private var active = 0

    fun setItems(sources: List<LiveSource>, active: Int) {
        items.clear()
        items.addAll(sources)
        this.active = active
        notifyDataSetChanged()
    }

    fun get(position: Int): LiveSource {
        return items[position]
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_source, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val source = items[position]
        holder.name.text = source.displayName()
        holder.url.text = source.url
        holder.active.visibility = if (position == active) View.VISIBLE else View.GONE
        val index = position
        holder.itemView.setOnClickListener { listener.onSourceClick(index) }
        holder.itemView.setOnLongClickListener {
            listener.onSourceLongClick(index)
            true
        }
    }

    override fun getItemCount(): Int {
        return items.size
    }

    class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        val name: TextView = itemView.findViewById(R.id.src_name)
        val url: TextView = itemView.findViewById(R.id.src_url)
        val active: TextView = itemView.findViewById(R.id.src_active)
    }
}
