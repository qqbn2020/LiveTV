package com.livetv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.model.Group

class GroupAdapter(private val listener: Listener) : RecyclerView.Adapter<GroupAdapter.Holder>() {

    interface Listener {
        fun onGroupClick(position: Int)

        fun onGroupFocus(position: Int)

        fun onGroupLongClick(position: Int)
    }

    private val items: MutableList<Group> = ArrayList()
    private var selected = 0

    fun setItems(groups: List<Group>, selected: Int) {
        items.clear()
        items.addAll(groups)
        this.selected = selected
        notifyDataSetChanged()
    }

    fun setSelected(selected: Int) {
        this.selected = selected
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_group, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val group = items[position]
        holder.name.text = group.name
        holder.itemView.isSelected = position == selected
        val index = position
        holder.itemView.setOnClickListener { listener.onGroupClick(index) }
        holder.itemView.setOnFocusChangeListener { _, hasFocus -> if (hasFocus) listener.onGroupFocus(index) }
        holder.itemView.setOnLongClickListener {
            listener.onGroupLongClick(index)
            true
        }
    }

    override fun getItemCount(): Int {
        return items.size
    }

    class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        val name: TextView = itemView.findViewById(R.id.group_name)
    }
}
