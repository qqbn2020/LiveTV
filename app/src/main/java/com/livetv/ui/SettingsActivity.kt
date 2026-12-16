package com.livetv.ui

import android.os.Bundle
import android.view.View
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.Store
import com.livetv.data.EpgRepository
import com.livetv.model.LiveSource
import com.livetv.net.LanServer
import com.livetv.player.PlayerController
import com.livetv.ui.adapter.SourceAdapter
import com.livetv.ui.dialog.SourceEditDialog

class SettingsActivity : AppCompatActivity(), SourceAdapter.Listener, SourceEditDialog.Listener {

    private lateinit var list: RecyclerView
    private lateinit var hint: TextView
    private lateinit var adapter: SourceAdapter
    private var sources: List<LiveSource> = ArrayList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        immersive()
        list = findViewById(R.id.source_list)
        hint = findViewById(R.id.source_hint)
        list.layoutManager = LinearLayoutManager(this)
        adapter = SourceAdapter(this)
        list.adapter = adapter
        findViewById<View>(R.id.btn_add).setOnClickListener {
            SourceEditDialog.show(this, -1, null)
        }
        findViewById<View>(R.id.btn_refresh).setOnClickListener {
            EpgRepository.clear()
            Store.bumpReload(this)
            Toast.makeText(this, "已触发刷新", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<View>(R.id.btn_playback).setOnClickListener { playbackSettings() }
        findViewById<View>(R.id.btn_about).setOnClickListener {
            AlertDialog.Builder(this, R.style.DialogTheme)
                .setTitle(R.string.app_name)
                .setMessage(R.string.about_text)
                .setPositiveButton(R.string.confirm, null)
                .show()
        }
        reload()
    }

    @Suppress("DEPRECATION")
    private fun immersive() {
        window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN, WindowManager.LayoutParams.FLAG_FULLSCREEN)
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                or View.SYSTEM_UI_FLAG_FULLSCREEN
                or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            )
    }

    private fun reload() {
        sources = Store.sources(this)
        val active = Store.activeIndex(this)
        adapter.setItems(sources, active)
        hint.text = if (sources.isEmpty()) getString(R.string.empty_source) else getString(R.string.click_to_switch)
    }

    override fun onSourceClick(position: Int) {
        Store.setActive(this, position)
        Store.bumpReload(this)
        finish()
    }

    override fun onSourceLongClick(position: Int) {
        SourceEditDialog.show(this, position, adapter.get(position))
    }

    override fun onSourceSaved(index: Int, source: LiveSource) {
        if (index < 0) {
            val created = Store.add(this, source)
            Store.setActive(this, created)
        } else {
            Store.update(this, index, source)
        }
        Store.bumpReload(this)
        reload()
        Toast.makeText(this, R.string.save, Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onSourceDeleted(index: Int) {
        Store.remove(this, index)
        Store.bumpReload(this)
        reload()
    }

    private fun playbackSettings() {
        val items = arrayOf(
            getString(R.string.aspect) + "：" + aspectName(Store.aspect(this)),
            getString(R.string.buffer_seconds) + "：" + Store.buffer(this) + "s",
            getString(R.string.cross_group) + "：" + onOff(Store.crossGroup(this)),
            getString(R.string.auto_start) + "：" + onOff(Store.autoStart(this)),
            getString(R.string.timeshift) + "：" + onOff(Store.timeshift(this)),
            getString(R.string.timeshift_window) + "：" + getString(R.string.minutes, Store.timeshiftMinutes(this)),
            getString(R.string.decode_mode) + "：" + decodeName(Store.decodeMode(this)),
            getString(R.string.show_hidden) + "：" + onOff(Store.showHiddenGroups(this)),
            lanEntry(),
            getString(R.string.danmaku) + "：" + onOff(Store.danmaku(this)),
            getString(R.string.player_engine) + "：" + engineName(Store.playerEngine(this))
        )
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.playback_settings)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> chooseAspect()
                    1 -> chooseBuffer()
                    2 -> {
                        Store.setCrossGroup(this, !Store.crossGroup(this))
                        playbackSettings()
                    }
                    3 -> {
                        Store.setAutoStart(this, !Store.autoStart(this))
                        playbackSettings()
                    }
                    4 -> {
                        Store.setTimeshift(this, !Store.timeshift(this))
                        playbackSettings()
                    }
                    5 -> chooseTimeshiftWindow()
                    6 -> chooseDecode()
                    7 -> {
                        Store.setShowHiddenGroups(this, !Store.showHiddenGroups(this))
                        Store.bumpReload(this)
                        playbackSettings()
                    }
                    9 -> {
                        Store.setDanmaku(this, !Store.danmaku(this))
                        playbackSettings()
                    }
                    10 -> chooseEngine()
                    else -> {
                        val enabled = !Store.lanServer(this)
                        Store.setLanServer(this, enabled)
                        if (enabled) {
                            val address = LanServer.address()
                            Toast.makeText(
                                this,
                                if (address == null) "局域网地址不可用" else "手机浏览器访问：$address",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        Store.bumpReload(this)
                        playbackSettings()
                    }
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun decodeName(mode: Int): String {
        return getString(if (mode == 1) R.string.decode_soft else R.string.decode_auto)
    }

    private fun engineName(engine: Int): String {
        if (engine == 1) return getString(R.string.engine_ijk)
        if (engine == 2) return getString(R.string.engine_mpv)
        return getString(R.string.engine_exo)
    }

    private fun chooseEngine() {
        val items = arrayOf(
            getString(R.string.engine_exo),
            getString(R.string.engine_ijk),
            getString(R.string.engine_mpv)
        )
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.player_engine)
            .setSingleChoiceItems(items, Store.playerEngine(this)) { dialog, which ->
                if (!PlayerController.available(which)) {
                    Toast.makeText(this, R.string.engine_unavailable, Toast.LENGTH_LONG).show()
                    dialog.dismiss()
                    return@setSingleChoiceItems
                }
                Store.setPlayerEngine(this, which)
                Store.bumpReload(this)
                dialog.dismiss()
                playbackSettings()
            }
            .setNeutralButton(R.string.engine_restart_hint, null)
            .show()
    }

    private fun lanEntry(): String {
        val enabled = Store.lanServer(this)
        val address = if (enabled) LanServer.address() else null
        return getString(R.string.lan_server) + "：" + onOff(enabled) + (if (address == null) "" else "  $address")
    }

    private fun chooseDecode() {
        val items = arrayOf(getString(R.string.decode_auto), getString(R.string.decode_soft))
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.decode_mode)
            .setSingleChoiceItems(items, Store.decodeMode(this)) { dialog, which ->
                Store.setDecodeMode(this, which)
                Store.bumpReload(this)
                dialog.dismiss()
                playbackSettings()
            }
            .show()
    }

    private fun chooseTimeshiftWindow() {
        val values = intArrayOf(5, 10, 30)
        val items = arrayOf(
            getString(R.string.minutes, 5),
            getString(R.string.minutes, 10),
            getString(R.string.minutes, 30)
        )
        var checked = 1
        for (i in values.indices) if (values[i] == Store.timeshiftMinutes(this)) checked = i
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.timeshift_window)
            .setSingleChoiceItems(items, checked) { dialog, which ->
                Store.setTimeshiftMinutes(this, values[which])
                dialog.dismiss()
                playbackSettings()
            }
            .show()
    }

    private fun aspectName(aspect: Int): String {
        if (aspect == 1) return getString(R.string.aspect_fill)
        if (aspect == 2) return getString(R.string.aspect_zoom)
        return getString(R.string.aspect_fit)
    }

    private fun onOff(value: Boolean): String {
        return if (value) "开" else "关"
    }

    private fun chooseAspect() {
        val items = arrayOf(
            getString(R.string.aspect_fit),
            getString(R.string.aspect_fill),
            getString(R.string.aspect_zoom)
        )
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.aspect)
            .setSingleChoiceItems(items, Store.aspect(this)) { dialog, which ->
                Store.setAspect(this, which)
                dialog.dismiss()
                playbackSettings()
            }
            .show()
    }

    private fun chooseBuffer() {
        val values = intArrayOf(4, 8, 15, 30)
        val items = arrayOf("4 秒", "8 秒", "15 秒", "30 秒")
        var checked = 1
        for (i in values.indices) if (values[i] == Store.buffer(this)) checked = i
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.buffer_seconds)
            .setSingleChoiceItems(items, checked) { dialog, which ->
                Store.setBuffer(this, values[which])
                dialog.dismiss()
                playbackSettings()
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        immersive()
    }
}
