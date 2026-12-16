package com.livetv.ui.dialog

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDialogFragment
import androidx.fragment.app.FragmentActivity

import com.livetv.R
import com.livetv.model.LiveSource

class SourceEditDialog : AppCompatDialogFragment() {

    interface Listener {
        fun onSourceSaved(index: Int, source: LiveSource)

        fun onSourceDeleted(index: Int)
    }

    private lateinit var name: EditText
    private lateinit var url: EditText
    private lateinit var epg: EditText
    private lateinit var ua: EditText
    private var index = -1
    private var editing = false

    override fun onCreateDialog(savedInstanceState: Bundle?): AlertDialog {
        val args = arguments ?: Bundle()
        index = args.getInt(ARG_INDEX, -1)
        editing = index >= 0
        val view = LayoutInflater.from(requireContext()).inflate(R.layout.dialog_source, null)
        view.findViewById<TextView>(R.id.dialog_title).setText(if (editing) R.string.edit_source else R.string.new_source)
        name = view.findViewById(R.id.edit_name)
        url = view.findViewById(R.id.edit_url)
        epg = view.findViewById(R.id.edit_epg)
        ua = view.findViewById(R.id.edit_ua)
        name.setText(args.getString(ARG_NAME, ""))
        url.setText(args.getString(ARG_URL, ""))
        epg.setText(args.getString(ARG_EPG, ""))
        ua.setText(args.getString(ARG_UA, ""))
        view.findViewById<View>(R.id.btn_file).setOnClickListener { pickFile() }
        val builder = AlertDialog.Builder(requireContext(), R.style.DialogTheme)
            .setView(view)
            .setPositiveButton(R.string.save, null)
            .setNegativeButton(R.string.cancel, null)
        if (editing) builder.setNeutralButton(R.string.delete, null)
        val dialog = builder.create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save() }
            if (editing) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { confirmDelete() }
            }
        }
        return dialog
    }

    @Suppress("DEPRECATION")
    override fun onStart() {
        super.onStart()
        val window = dialog?.window ?: return
        val screen = resources.displayMetrics.widthPixels
        val width = minOf(screen - dp(32), dp(720))
        window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
    }

    private fun dp(value: Int): Int {
        return (value * resources.displayMetrics.density).toInt()
    }

    private fun pickFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
        intent.addCategory(Intent.CATEGORY_OPENABLE)
        intent.type = "*/*"
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, REQUEST_FILE)
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "无法打开文件选择器", Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FILE || resultCode != Activity.RESULT_OK || data == null) return
        val uri: Uri = data.data ?: return
        try {
            requireContext().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        url.setText(uri.toString())
    }

    private fun save() {
        var textName = name.text.toString().trim()
        val textUrl = url.text.toString().trim()
        if (textUrl.isEmpty()) {
            Toast.makeText(requireContext(), "请填写直播源地址", Toast.LENGTH_SHORT).show()
            return
        }
        if (textName.isEmpty()) textName = "直播源 " + (maxOf(0, index) + 1)
        val source = LiveSource(textName, textUrl)
        source.epg = epg.text.toString().trim()
        source.ua = ua.text.toString().trim()
        val activity = activity
        if (activity !is Listener) {
            dismiss()
            return
        }
        activity.onSourceSaved(index, source)
        dismiss()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(requireContext(), R.style.DialogTheme)
            .setMessage(R.string.delete_source_confirm)
            .setPositiveButton(R.string.delete) { _, _ ->
                val activity = activity
                if (activity is Listener) activity.onSourceDeleted(index)
                dismiss()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    companion object {

        private const val ARG_INDEX = "index"
        private const val ARG_NAME = "name"
        private const val ARG_URL = "url"
        private const val ARG_EPG = "epg"
        private const val ARG_UA = "ua"
        private const val REQUEST_FILE = 1001

        fun show(activity: FragmentActivity, index: Int, source: LiveSource?) {
            val dialog = SourceEditDialog()
            val args = Bundle()
            args.putInt(ARG_INDEX, index)
            if (source != null) {
                args.putString(ARG_NAME, source.name)
                args.putString(ARG_URL, source.url)
                args.putString(ARG_EPG, source.epg)
                args.putString(ARG_UA, source.ua)
            }
            dialog.arguments = args
            dialog.show(activity.supportFragmentManager, "source_edit")
        }
    }
}
