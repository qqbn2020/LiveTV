package com.livetv.ui.adapter

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.model.Channel
import com.livetv.model.EpgProgram
import com.livetv.util.Fmt

class ProgramAdapter(
    private val channel: Channel?,
    private val listener: Listener
) : RecyclerView.Adapter<ProgramAdapter.Holder>() {

    interface Listener {
        fun onProgramClick(position: Int)
    }

    private val items: MutableList<EpgProgram> = ArrayList()

    fun setItems(programs: List<EpgProgram>) {
        items.clear()
        items.addAll(programs)
        notifyDataSetChanged()
    }

    fun get(position: Int): EpgProgram {
        return items[position]
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_program, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val program = items[position]
        holder.time.text = Fmt.range(program.startTime, program.endTime)
        holder.title.text = program.title
        holder.tag.visibility =
            if (channel != null && channel.hasCatchup() && program.isPast()) View.VISIBLE else View.GONE
        val color = ContextCompat.getColor(
            holder.itemView.context,
            if (program.isPlaying()) R.color.accent else R.color.text
        )
        holder.title.setTextColor(color)
        val index = position
        holder.itemView.setOnClickListener { listener.onProgramClick(index) }
    }

    override fun getItemCount(): Int {
        return items.size
    }

    class Holder(itemView: View) : RecyclerView.ViewHolder(itemView) {

        val time: TextView = itemView.findViewById(R.id.prog_time)
        val title: TextView = itemView.findViewById(R.id.prog_title)
        val tag: TextView = itemView.findViewById(R.id.prog_tag)
    }
}
