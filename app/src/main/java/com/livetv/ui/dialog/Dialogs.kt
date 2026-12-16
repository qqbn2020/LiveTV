package com.livetv.ui.dialog

import android.content.Context
import android.view.LayoutInflater
import android.widget.TextView
import android.widget.Toast

import androidx.appcompat.app.AlertDialog
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.model.Channel
import com.livetv.model.EpgProgram
import com.livetv.ui.adapter.ProgramAdapter
import com.livetv.util.Fmt

object Dialogs {

    interface ProgramListener {
        fun onCatchup(program: EpgProgram)
    }

    interface LineListener {
        fun onLine(index: Int)
    }

    interface MenuListener {
        fun onFavorite()

        fun onLines()

        fun onPrograms()
    }

    interface GroupListener {
        fun onToggleHidden()
    }

    fun programs(context: Context, channel: Channel?, listener: ProgramListener) {
        if (channel == null) return
        if (channel.programs.isEmpty()) {
            Toast.makeText(context, R.string.no_program, Toast.LENGTH_SHORT).show()
            return
        }
        val view = LayoutInflater.from(context).inflate(R.layout.dialog_list, null)
        val title = view.findViewById<TextView>(R.id.dialog_title)
        title.text = context.getString(R.string.programs) + " · " + channel.name
        val list = view.findViewById<RecyclerView>(R.id.dialog_list)
        list.layoutManager = LinearLayoutManager(context)

        var holder: AlertDialog? = null
        val adapter = ProgramAdapter(channel, object : ProgramAdapter.Listener {
            override fun onProgramClick(position: Int) {
                val program = channel.programs[position]
                if (program.isPast()) {
                    if (!channel.hasCatchup()) {
                        Toast.makeText(context, R.string.no_catchup, Toast.LENGTH_SHORT).show()
                        return
                    }
                    holder?.dismiss()
                    listener.onCatchup(program)
                } else {
                    Toast.makeText(context, R.string.no_program, Toast.LENGTH_SHORT).show()
                }
            }
        })
        list.adapter = adapter
        adapter.setItems(channel.programs)

        holder = AlertDialog.Builder(context, R.style.DialogTheme)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .create()
        holder.show()
    }

    fun lines(context: Context, channel: Channel?, listener: LineListener) {
        if (channel == null || channel.urls.size <= 1) {
            Toast.makeText(context, "该频道只有一条线路", Toast.LENGTH_SHORT).show()
            return
        }
        val items = Array(channel.urls.size) { "线路 " + (it + 1) + "  " + Fmt.host(channel.urls[it]) }
        AlertDialog.Builder(context, R.style.DialogTheme)
            .setTitle(channel.name + " · " + context.getString(R.string.lines))
            .setItems(items) { _, which -> listener.onLine(which) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun channelMenu(context: Context, channel: Channel?, favorite: Boolean, listener: MenuListener) {
        if (channel == null) return
        val items = arrayOf(
            context.getString(if (favorite) R.string.favorite_remove else R.string.favorite_add),
            context.getString(R.string.line_switch),
            context.getString(R.string.programs)
        )
        AlertDialog.Builder(context, R.style.DialogTheme)
            .setTitle(channel.name)
            .setItems(items) { _, which ->
                if (which == 0) listener.onFavorite()
                else if (which == 1) listener.onLines()
                else listener.onPrograms()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun groupMenu(context: Context, group: String, hidden: Boolean, listener: GroupListener) {
        val items = arrayOf(context.getString(if (hidden) R.string.show_hidden else R.string.hide_group))
        AlertDialog.Builder(context, R.style.DialogTheme)
            .setTitle(context.getString(R.string.group_menu) + " · " + group)
            .setItems(items) { _, _ -> listener.onToggleHidden() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }
}
