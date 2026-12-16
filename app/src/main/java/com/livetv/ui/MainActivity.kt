package com.livetv.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView

import com.livetv.R
import com.livetv.Store
import com.livetv.data.EpgRepository
import com.livetv.data.LiveLoader
import com.livetv.model.Channel
import com.livetv.model.EpgProgram
import com.livetv.model.Group
import com.livetv.model.LiveSource
import com.livetv.model.Playlist
import com.livetv.net.LanServer
import com.livetv.player.DanmakuItem
import com.livetv.player.DanmakuRepository
import com.livetv.player.DanmakuView
import com.livetv.player.PlayerController
import com.livetv.ui.adapter.ChannelAdapter
import com.livetv.ui.adapter.GroupAdapter
import com.livetv.ui.dialog.Dialogs
import com.livetv.util.Fmt

class MainActivity : AppCompatActivity(), GroupAdapter.Listener, ChannelAdapter.Listener, PlayerController.Listener {

    private lateinit var controller: PlayerController
    private var playerConfigToken = -1
    private lateinit var playerContainer: ViewGroup

    private lateinit var root: View
    private lateinit var touchLayer: View
    private lateinit var infoBar: View
    private lateinit var panel: View
    private lateinit var toolbar: View
    private lateinit var timeshiftBar: View
    private lateinit var tsSeek: SeekBar
    private lateinit var tsState: TextView
    private lateinit var tsClock: TextView
    private lateinit var hint: TextView
    private lateinit var loadingPanel: View
    private lateinit var numberInput: TextView

    private lateinit var chNumber: TextView
    private lateinit var chName: TextView
    private lateinit var chProgram: TextView
    private lateinit var chClock: TextView
    private lateinit var chNext: TextView
    private lateinit var loadingText: TextView

    private lateinit var progress: ProgressBar

    private lateinit var groupList: RecyclerView
    private lateinit var channelList: RecyclerView

    private lateinit var groupAdapter: GroupAdapter
    private lateinit var channelAdapter: ChannelAdapter
    private lateinit var danmakuView: DanmakuView
    private var danmakuGen = 0

    private val handler = Handler(Looper.getMainLooper())

    /** 弹幕必须跟随播放器位置，而不是墙钟：暂停/缓冲/时移都靠它保持同步。 */
    private val danmakuTickTask = object : Runnable {
        override fun run() {
            if (Store.danmaku(this@MainActivity)) {
                danmakuView.setPosition(controller.position())
            }
            handler.postDelayed(this, 250)
        }
    }

    private var playlist: Playlist? = null
    private var groups: MutableList<Group> = ArrayList()
    private var currentGroup: Group? = null
    private var searchGroup: Group? = null
    private var groupIndex = 0
    private var channelIndex = -1

    private var playing: Channel? = null
    private var loadedSource: LiveSource? = null
    private var loadedToken = -1
    private var loading = false
    private var isTv = false
    private var panelVisible = false
    private var toolbarVisible = false
    private var okLong = false
    private var sourcePromptShown = false
    private var seekDragging = false
    private var lastBack = 0L
    private var reloadSeq = 0
    private var epgGen = 0
    private var searchKeyword = ""

    private var number = ""
    private var restoreGroup = ""
    private var restoreName = ""

    private lateinit var gestureDetector: GestureDetector

    private val clockTask = object : Runnable {
        override fun run() {
            updateInfo()
            handler.postDelayed(this, 20000)
        }
    }

    private val hideToolbarTask = object : Runnable {
        override fun run() {
            if (seekDragging) {
                handler.postDelayed(this, 2000)
                return
            }
            hideToolbar()
        }
    }

    /** INFO 信息条按需显示，几秒后自动隐藏，避免长期遮挡直播画面。 */
    private val hideInfoTask = Runnable { infoBar.visibility = View.GONE }

    private val numberJumpTask = Runnable { jumpByNumber() }

    private val seekTask = object : Runnable {
        override fun run() {
            updateSeekBar()
            if (toolbarVisible) handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        isTv = packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)
        bindViews()
        immersive()
        handleIntent(intent)
        setupPlayer()
        setupLists()
        setupGestures()
        showLoading(getString(R.string.loading))
        startDanmakuTicker()
        reload()
    }

    private fun bindViews() {
        root = findViewById(R.id.root)
        playerContainer = findViewById(R.id.player_view)
        danmakuView = findViewById(R.id.danmaku_view)
        touchLayer = findViewById(R.id.touch_layer)
        infoBar = findViewById(R.id.info_bar)
        panel = findViewById(R.id.panel)
        toolbar = findViewById(R.id.toolbar)
        timeshiftBar = findViewById(R.id.timeshift_bar)
        tsSeek = findViewById(R.id.ts_seek)
        tsState = findViewById(R.id.ts_state)
        tsClock = findViewById(R.id.ts_clock)
        hint = findViewById(R.id.hint)
        loadingPanel = findViewById(R.id.loading_panel)
        numberInput = findViewById(R.id.number_input)
        chNumber = findViewById(R.id.ch_number)
        chName = findViewById(R.id.ch_name)
        chProgram = findViewById(R.id.ch_program)
        chClock = findViewById(R.id.ch_clock)
        chNext = findViewById(R.id.ch_next)
        loadingText = findViewById(R.id.loading_text)
        progress = findViewById(R.id.prog)
        groupList = findViewById(R.id.group_list)
        channelList = findViewById(R.id.channel_list)
        root.isFocusable = true
        root.isFocusableInTouchMode = true
        root.requestFocus()
        timeshiftBar.visibility = View.GONE
        toolbar.visibility = View.GONE
        hint.visibility = View.GONE
        numberInput.visibility = View.GONE
        findViewById<View>(R.id.btn_back30).setOnClickListener {
            controller.seekBack(30000)
            updateSeekBar()
            showToolbar()
        }
        findViewById<View>(R.id.btn_forward30).setOnClickListener {
            controller.seekForward(30000)
            updateSeekBar()
            showToolbar()
        }
        findViewById<View>(R.id.btn_live).setOnClickListener {
            controller.seekToLive()
            updateSeekBar()
            showToolbar()
        }
        tsSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                val duration = controller.duration()
                if (duration > 0) {
                    tsClock.text = Fmt.duration(duration * progress / 1000) + " / " + Fmt.duration(duration)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                seekDragging = true
                handler.removeCallbacks(seekTask)
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                seekDragging = false
                val duration = controller.duration()
                if (duration > 0 && seekBar != null) {
                    controller.seekTo(duration * seekBar.progress / 1000)
                }
                updateSeekBar()
                showToolbar()
            }
        })
        findViewById<View>(R.id.btn_channels).setOnClickListener { showPanel() }
        findViewById<View>(R.id.btn_programs).setOnClickListener { openPrograms() }
        findViewById<View>(R.id.btn_lines).setOnClickListener { openLines() }
        findViewById<View>(R.id.btn_settings).setOnClickListener { openSettings() }
        findViewById<View>(R.id.btn_search).setOnClickListener { openSearch() }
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

    private fun setupPlayer() {
        if (this::controller.isInitialized) controller.release()
        controller = PlayerController(this, playerContainer, this)
        playerConfigToken = configToken()
    }

    /** 解码器与缓冲参数是 ExoPlayer 构造参数，变化后必须重建控制器。 */
    private fun configToken(): Int {
        return Store.playerEngine(this) * 1000000 + Store.decodeMode(this) * 100000 + Store.buffer(this)
    }

    private fun setupLists() {
        groupList.layoutManager = LinearLayoutManager(this)
        channelList.layoutManager = LinearLayoutManager(this)
        groupAdapter = GroupAdapter(this)
        channelAdapter = ChannelAdapter(this)
        groupList.adapter = groupAdapter
        channelList.adapter = channelAdapter
        channelList.itemAnimator = null
    }

    private fun setupGestures() {
        gestureDetector = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean {
                return true
            }

            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (panelVisible) hidePanel() else showPanel()
                return true
            }

            override fun onDoubleTap(e: MotionEvent): Boolean {
                showToolbar()
                return true
            }

            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (e1 == null) return false
                val dx = e2.x - e1.x
                val dy = e2.y - e1.y
                if (kotlin.math.abs(dy) > kotlin.math.abs(dx) && kotlin.math.abs(dy) > 90) {
                    switchChannel(if (dy < 0) 1 else -1)
                    return true
                }
                if (kotlin.math.abs(dx) > 120 && !panelVisible) {
                    showPanel()
                    return true
                }
                return false
            }
        })
        touchLayer.setOnTouchListener { _, event -> gestureDetector.onTouchEvent(event) }
    }

    private fun handleIntent(intent: Intent?) {
        if (intent == null) return
        val data: Uri = intent.data ?: return
        if ("livetv" != data.scheme) return
        var url = data.getQueryParameter("url")?.trim() ?: return
        if (url.isEmpty()) return
        // 深链来自浏览器/其他 App，禁止借此读取本机任意文件
        val lower = url.lowercase()
        if (!(lower.startsWith("http://") || lower.startsWith("https://") || lower.startsWith("content://"))) {
            Toast.makeText(this, R.string.unsupported_source_url, Toast.LENGTH_LONG).show()
            return
        }
        val sources = Store.sources(this)
        for (i in sources.indices) {
            val existing = sources[i]
            if (existing.url.trim() == url) {
                Store.setActive(this, i)
                Store.bumpReload(this)
                return
            }
        }
        val name = data.getQueryParameter("name")
        val epg = data.getQueryParameter("epg")
        val source = LiveSource(if (name.isNullOrBlank()) Fmt.host(url) else name.trim(), url)
        if (epg != null) source.epg = epg.trim()
        val ua = data.getQueryParameter("ua")
        if (ua != null) source.ua = ua.trim()
        val index = Store.add(this, source)
        Store.setActive(this, index)
        Store.bumpReload(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
        reload()
    }

    private fun reload() {
        if (playerConfigToken != configToken()) setupPlayer()
        reloadSeq++
        searchKeyword = ""
        val source = Store.activeSource(this)
        loadedSource = source
        loadedToken = Store.reloadToken(this)
        val current = playing
        restoreGroup = current?.group ?: ""
        restoreName = current?.name ?: ""
        if (current == null && source != null) {
            val last = Store.lastChannel(this, source)
            val separator = last.indexOf('|')
            if (separator > 0) {
                restoreGroup = last.substring(0, separator)
                restoreName = last.substring(separator + 1)
            }
        }
        if (source == null) {
            loading = false
            hideLoading()
            showEmpty()
            return
        }
        loading = true
        showLoading(getString(R.string.loading))
        val seq = reloadSeq
        Thread {
            try {
                val parsed = LiveLoader.load(this, source)
                handler.post {
                    if (seq != reloadSeq) return@post
                    applyPlaylist(parsed)
                }
            } catch (e: Exception) {
                handler.post {
                    if (seq != reloadSeq) return@post
                    fail(e)
                }
            }
        }.start()
    }

    private fun applyPlaylist(parsed: Playlist?) {
        if (isFinishing || isDestroyed) return
        loading = false
        hideLoading()
        if (parsed == null || parsed.isEmpty()) {
            clearPlayback()
            Toast.makeText(this, R.string.empty_playlist, Toast.LENGTH_LONG).show()
            hint.setText(R.string.empty_playlist)
            hint.visibility = View.VISIBLE
            return
        }
        playlist = parsed
        sourcePromptShown = false
        buildGroups()
        if (parsed.warnings.isNotEmpty()) {
            val message = getString(R.string.source_warning, parsed.warnings.size, parsed.warnings[0])
            Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        }
        if (groups.isEmpty()) {
            Toast.makeText(this, R.string.empty_playlist, Toast.LENGTH_LONG).show()
            return
        }
        var target = find(restoreGroup, restoreName)
        if (target == null) target = firstChannel()
        if (target == null) return
        val gi = indexOfGroup(target)
        groupAdapter.setItems(groups, gi)
        selectGroup(gi)
        val ci = currentGroup?.channels?.indexOf(target) ?: -1
        playChannel(if (ci < 0) 0 else ci)
        loadEpg()
        hint.setText(R.string.hint_bar)
        if (isTv) hint.visibility = View.GONE
        root.requestFocus()
        handler.removeCallbacks(clockTask)
        handler.post(clockTask)
    }

    private fun fail(e: Exception?) {
        if (isFinishing || isDestroyed) return
        loading = false
        hideLoading()
        clearPlayback()
        val message = if (e == null || e.message == null) {
            getString(R.string.load_failed)
        } else {
            getString(R.string.load_failed) + "：" + e.message
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        hint.text = message
        hint.visibility = View.VISIBLE
        if (loadedSource == null) showEmpty()
    }

    /** 刷新失败时不要留着上一份频道列表和画面，避免误以为刷新成功。 */
    private fun clearPlayback() {
        playlist = null
        groups.clear()
        currentGroup = null
        searchGroup = null
        searchKeyword = ""
        playing = null
        controller.stop()
        groupAdapter.setItems(groups, 0)
        channelAdapter.setItems(ArrayList(), -1)
        hidePanel()
        hideToolbar()
        infoBar.visibility = View.GONE
    }

    private fun showEmpty() {
        hint.setText(R.string.no_source)
        hint.visibility = View.VISIBLE
        // 启动后首次发现没有直播源时，弹窗引导用户去配置，而不是默默跳到设置页。
        if (!sourcePromptShown && !isFinishing && !isDestroyed) {
            sourcePromptShown = true
            AlertDialog.Builder(this)
                .setTitle(R.string.no_source_title)
                .setMessage(R.string.no_source_message)
                .setCancelable(false)
                .setPositiveButton(R.string.go_config) { _, _ -> openSettings() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
    }

    private fun loadEpg() {
        val epgUrl = playlist?.epgUrl?.trim()
        if (epgUrl.isNullOrEmpty()) return
        val channels = playlist?.allChannels() ?: return
        val gen = ++epgGen
        Thread {
            try {
                EpgRepository.load(this, epgUrl, channels)
            } catch (e: Exception) {
                Log.w("LiveTV", "EPG load failed", e)
            }
            handler.post {
                if (isFinishing || isDestroyed || gen != epgGen || playlist == null) return@post
                updateInfo()
                if (panelVisible) {
                    val focused = channelList.hasFocus()
                    channelAdapter.refresh()
                    if (focused) channelList.requestFocus()
                }
            }
        }.start()
    }

    private fun buildGroups() {
        groups = ArrayList()
        searchGroup = null
        val playlist = this.playlist ?: return
        val hidden = Store.hiddenGroups(this)
        val showHidden = Store.showHiddenGroups(this)
        val favorites = ArrayList<Channel>()
        for (channel in playlist.allChannels()) {
            if (Store.isFavorite(this, channel)) favorites.add(channel)
        }
        if (favorites.isNotEmpty()) {
            val favorite = Group(getString(R.string.group_favorites))
            favorite.channels.addAll(favorites)
            groups.add(favorite)
        }
        LanServer.get().update(playlist.allChannels())
        LanServer.get().setEpgUrl(playlist.epgUrl)
        if (Store.lanServer(this)) LanServer.get().start(playlist.allChannels())
        else LanServer.get().stop()
        for (group in playlist.groups) {
            if (group.isEmpty()) continue
            if (!showHidden && hidden.contains(group.name)) continue
            groups.add(group)
        }
        // 搜索结果要能跨收藏/隐藏分组操作后保留
        if (searchKeyword.isNotEmpty()) {
            val result = createSearchGroup(searchKeyword)
            if (result.channels.isNotEmpty()) {
                groups.add(0, result)
                searchGroup = result
            }
        }
    }

    private fun createSearchGroup(keyword: String): Group {
        val result = Group(getString(R.string.search) + "：" + keyword)
        val playlist = this.playlist ?: return result
        val key = keyword.lowercase()
        for (channel in playlist.allChannels()) {
            val name = channel.name.lowercase()
            val tvgName = channel.tvgName.lowercase()
            if (name.contains(key) || tvgName.contains(key) || channel.number == keyword) {
                result.channels.add(channel)
            }
        }
        return result
    }

    private fun firstChannel(): Channel? {
        for (group in groups) {
            if (group.channels.isNotEmpty()) return group.channels[0]
        }
        return null
    }

    private fun find(groupName: String, channelName: String): Channel? {
        if (channelName.isEmpty()) return null
        for (group in groups) {
            for (channel in group.channels) {
                if (channel.name == channelName &&
                    (groupName.isEmpty() || channel.group == groupName || group.name == groupName)
                ) {
                    return channel
                }
            }
        }
        return null
    }

    private fun indexOfGroup(channel: Channel): Int {
        var fallback = -1
        for (i in groups.indices) {
            val group = groups[i]
            if (group.channels.contains(channel)) {
                if (fallback < 0) fallback = i
                if (group.name == channel.group) return i
            }
        }
        return if (fallback < 0) 0 else fallback
    }

    private fun selectGroup(index: Int) {
        if (groups.isEmpty()) return
        var i = index
        if (i < 0) i = 0
        if (i >= groups.size) i = groups.size - 1
        groupIndex = i
        val group = groups[i]
        currentGroup = group
        groupAdapter.setSelected(i)
        val channels = group.channels
        var selected = channels.indexOf(playing)
        if (selected < 0) selected = if (channels.isEmpty()) -1 else 0
        channelIndex = selected
        channelAdapter.setItems(channels, selected)
        groupList.scrollToPosition(i)
    }

    private fun playChannel(index: Int) {
        val group = currentGroup ?: return
        if (index < 0 || index >= group.channels.size) return
        val channel = group.channels[index]
        channelIndex = index
        channelAdapter.setSelected(index)
        playing = channel
        hideToolbar()
        showLoading(channel.name)
        controller.play(channel)
        loadDanmaku(channel)
        Store.saveLastChannel(this, loadedSource, channel)
        updateInfo()
    }

    private fun startDanmakuTicker() {
        handler.removeCallbacks(danmakuTickTask)
        handler.postDelayed(danmakuTickTask, 250)
    }

    private fun loadDanmaku(channel: Channel?) {
        val generation = ++danmakuGen
        danmakuView.clear()
        if (channel == null || channel.danmaku.trim().isEmpty() || !Store.danmaku(this)) {
            danmakuView.setActive(false)
            return
        }
        danmakuView.setActive(true)
        val url = channel.danmaku.trim()
        val ua = channel.ua
        val headers: Map<String, String> = channel.headers
        Thread {
            try {
                val items: List<DanmakuItem> = DanmakuRepository.load(this, url, ua, headers)
                handler.post {
                    val current = playing
                    if (generation == danmakuGen && current != null && current.danmaku == url) {
                        danmakuView.setItems(items)
                    }
                }
            } catch (_: Exception) {
            }
        }.start()
    }

    private fun syncDanmaku() {
        if (!Store.danmaku(this)) {
            danmakuGen++
            danmakuView.clear()
            danmakuView.setActive(false)
        } else {
            val channel = playing
            if (channel != null && !danmakuView.hasItems() && channel.danmaku.isNotEmpty()) {
                loadDanmaku(channel)
            }
        }
    }

    private fun switchChannel(step: Int) {
        val playlist = this.playlist ?: return
        val list: List<Channel> = if (Store.crossGroup(this)) {
            playlist.allChannels()
        } else {
            currentGroup?.channels ?: ArrayList()
        }
        if (list.isEmpty()) return
        var index = if (playing == null) -1 else list.indexOf(playing)
        if (index < 0) index = 0 else index = (index + step + list.size) % list.size
        val channel = list[index]
        selectGroup(indexOfGroup(channel))
        val position = currentGroup?.channels?.indexOf(channel) ?: -1
        playChannel(if (position < 0) 0 else position)
    }

    private fun updateInfo() {
        val channel = playing
        if (channel == null) {
            infoBar.visibility = View.GONE
            return
        }
        // 播放界面保持干净：信息条默认隐藏，仅在用户按 INFO 键时显示。
        // 这里只更新内容，不主动改变可见性，避免切台/定时刷新时把信息条弹出来。
        chNumber.text = channel.number
        chName.text = channel.name
        val now = channel.now()
        val next = channel.next()
        chProgram.text = now?.title ?: ""
        chNext.text = if (next == null) "" else getString(R.string.next) + " " + Fmt.time(next.startTime) + " " + next.title
        chClock.text = Fmt.clock(System.currentTimeMillis())
        progress.visibility = if (now == null) View.INVISIBLE else View.VISIBLE
        progress.progress = channel.progress()
    }

    private fun showLoading(text: String?) {
        loadingText.text = text
        loadingPanel.visibility = View.VISIBLE
    }

    private fun hideLoading() {
        loadingPanel.visibility = View.GONE
    }

    private fun showPanel() {
        if (groups.isEmpty()) {
            Toast.makeText(this, R.string.no_source, Toast.LENGTH_SHORT).show()
            return
        }
        panelVisible = true
        panel.visibility = View.VISIBLE
        toolbar.visibility = View.GONE
        toolbarVisible = false
        currentGroup?.let { channelAdapter.setItems(it.channels, channelIndex) }
        groupAdapter.setSelected(groupIndex)
        groupList.scrollToPosition(groupIndex)
        groupList.post {
            val manager = groupList.layoutManager as? LinearLayoutManager
            val first = manager?.findFirstVisibleItemPosition() ?: 0
            val child = groupList.getChildAt(groupIndex - (if (first < 0) 0 else first))
            if (child != null) child.requestFocus() else groupList.requestFocus()
        }
        hint.setText(R.string.hint_bar)
        hint.visibility = View.VISIBLE
    }

    private fun hidePanel() {
        panelVisible = false
        panel.visibility = View.GONE
        hint.visibility = View.GONE
        root.requestFocus()
    }

    private fun showToolbar() {
        toolbar.visibility = View.VISIBLE
        toolbarVisible = true
        if (controller.isSeekable()) {
            timeshiftBar.visibility = View.VISIBLE
            updateSeekBar()
        } else {
            timeshiftBar.visibility = View.GONE
        }
        handler.removeCallbacks(hideToolbarTask)
        handler.postDelayed(hideToolbarTask, 5000)
        val first = findViewById<View>(R.id.btn_channels)
        first?.post { first.requestFocus() }
        handler.removeCallbacks(seekTask)
        handler.post(seekTask)
    }

    private fun hideToolbar() {
        toolbar.visibility = View.GONE
        timeshiftBar.visibility = View.GONE
        toolbarVisible = false
        toolbar.clearFocus()
        handler.removeCallbacks(seekTask)
    }

    /** 刷新时移进度：直播边缘显示「直播」，回拖后显示落后时长。 */
    private fun updateSeekBar() {
        val seekable = controller.isSeekable()
        if (!seekable) {
            timeshiftBar.visibility = View.GONE
            return
        }
        if (!toolbarVisible) return
        timeshiftBar.visibility = View.VISIBLE
        val duration = controller.duration()
        val position = controller.position()
        if (duration <= 0) return
        if (!seekDragging) {
            val progress = (position * 1000 / duration).toInt()
            tsSeek.progress = maxOf(0, minOf(1000, progress))
        }
        val shown = if (seekDragging) duration * tsSeek.progress / 1000 else position
        tsClock.text = Fmt.duration(shown) + " / " + Fmt.duration(duration)
        val behind = maxOf(0L, duration - position)
        if (behind < 3000) tsState.setText(R.string.live_now)
        else tsState.text = getString(R.string.behind_live, Fmt.duration(behind))
    }

    private fun openPrograms() {
        Dialogs.programs(this, playing, object : Dialogs.ProgramListener {
            override fun onCatchup(program: EpgProgram) {
                val channel = playing ?: return
                controller.playCatchup(channel, program)
                showLoading(program.title)
            }
        })
    }

    private fun openLines() {
        Dialogs.lines(this, playing, object : Dialogs.LineListener {
            override fun onLine(index: Int) {
                val channel = playing ?: return
                channel.lineIndex = index
                controller.play(channel)
                showLoading(channel.name)
            }
        })
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    private fun openSearch() {
        hideToolbar()
        val input = EditText(this)
        input.isSingleLine = true
        input.setHint(R.string.search_hint)
        val padding = (16 * resources.displayMetrics.density).toInt()
        input.setPadding(padding, padding, padding, padding)
        AlertDialog.Builder(this, R.style.DialogTheme)
            .setTitle(R.string.search_channel)
            .setView(input)
            .setPositiveButton(R.string.search) { _, _ -> applySearch(input.text.toString()) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun applySearch(keyword: String?) {
        if (playlist == null || keyword == null) return
        searchKeyword = keyword.trim()
        if (searchKeyword.isEmpty()) {
            buildGroups()
            groupAdapter.setItems(groups, 0)
            return
        }
        if (createSearchGroup(searchKeyword).channels.isEmpty()) {
            Toast.makeText(this, R.string.search_empty, Toast.LENGTH_SHORT).show()
            return
        }
        buildGroups()
        groupAdapter.setItems(groups, 0)
        selectGroup(0)
        showPanel()
    }

    private fun toggleFavorite(channel: Channel?) {
        if (channel == null) return
        Store.toggleFavorite(this, channel)
        val groupName = currentGroup?.name ?: ""
        buildGroups()
        var index = 0
        for (i in groups.indices) if (groups[i].name == groupName) index = i
        groupAdapter.setItems(groups, index)
        selectGroup(index)
        channelAdapter.refresh()
        Toast.makeText(
            this,
            if (Store.isFavorite(this, channel)) R.string.favorite_add else R.string.favorite_remove,
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun appendNumber(digit: Int) {
        number += digit
        if (number.length > 3) number = number.substring(number.length - 3)
        numberInput.text = number
        numberInput.visibility = View.VISIBLE
        handler.removeCallbacks(numberJumpTask)
        handler.postDelayed(numberJumpTask, 1500)
    }

    private fun jumpByNumber() {
        val input = number
        number = ""
        numberInput.visibility = View.GONE
        handler.removeCallbacks(numberJumpTask)
        val playlist = this.playlist
        if (input.isEmpty() || playlist == null) return
        val list: List<Channel> = if (Store.crossGroup(this)) {
            playlist.allChannels()
        } else {
            currentGroup?.channels ?: ArrayList()
        }
        var match: Channel? = null
        for (channel in list) {
            if (channel.number == input || channel.number.equals("0$input", ignoreCase = true)) {
                match = channel
                break
            }
        }
        if (match == null) {
            for (channel in list) {
                if (channel.name.startsWith(input)) {
                    match = channel
                    break
                }
            }
        }
        val target = match
        if (target == null) {
            Toast.makeText(this, "未找到频道 $input", Toast.LENGTH_SHORT).show()
            return
        }
        selectGroup(indexOfGroup(target))
        val position = currentGroup?.channels?.indexOf(target) ?: -1
        if (position >= 0) playChannel(position)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val action = event.action

        if (code == KeyEvent.KEYCODE_BACK) {
            if (action == KeyEvent.ACTION_UP) {
                @Suppress("DEPRECATION")
                onBackPressed()
            }
            return true
        }
        if (code == KeyEvent.KEYCODE_MENU) {
            if (action == KeyEvent.ACTION_UP) openSettings()
            return true
        }
        if (action == KeyEvent.ACTION_DOWN && isDigit(code)) {
            appendNumber(digitOf(code))
            return true
        }
        if (action == KeyEvent.ACTION_DOWN && code == KeyEvent.KEYCODE_DEL && numberInput.visibility == View.VISIBLE) {
            if (number.isNotEmpty()) number = number.substring(0, number.length - 1)
            if (number.isEmpty()) {
                numberInput.visibility = View.GONE
                handler.removeCallbacks(numberJumpTask)
            } else {
                numberInput.text = number
            }
            return true
        }
        // INFO 只管顶部信息条，且要在 panel/toolbar 的提前返回之前处理
        if (code == KeyEvent.KEYCODE_INFO && action == KeyEvent.ACTION_UP) {
            handler.removeCallbacks(hideInfoTask)
            if (infoBar.visibility == View.VISIBLE) {
                infoBar.visibility = View.GONE
            } else {
                infoBar.visibility = View.VISIBLE
                handler.postDelayed(hideInfoTask, 6000)
            }
            return true
        }
        if (panelVisible) return super.dispatchKeyEvent(event)

        if (action == KeyEvent.ACTION_DOWN) {
            if (code == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                if (controller.isPlaying()) {
                    controller.pause()
                    showToolbar()
                } else {
                    controller.resume()
                    updateSeekBar()
                }
                return true
            }
            if (code == KeyEvent.KEYCODE_MEDIA_REWIND) {
                if (controller.isSeekable()) controller.seekBack(30000)
                showToolbar()
                return true
            }
            if (code == KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) {
                if (controller.isSeekable()) controller.seekForward(30000)
                showToolbar()
                return true
            }
        }

        if (toolbarVisible) return super.dispatchKeyEvent(event)

        if (action == KeyEvent.ACTION_DOWN) {
            when (code) {
                KeyEvent.KEYCODE_DPAD_UP,
                KeyEvent.KEYCODE_CHANNEL_UP,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    switchChannel(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_CHANNEL_DOWN,
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    switchChannel(1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_LEFT,
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    showPanel()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_CENTER,
                KeyEvent.KEYCODE_ENTER,
                KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                    if (event.repeatCount == 0) {
                        okLong = false
                    } else if (!okLong) {
                        okLong = true
                        openPrograms()
                    }
                    return true
                }
            }
        } else if (action == KeyEvent.ACTION_UP) {
            if (code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (!okLong) showPanel()
                okLong = false
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isDigit(code: Int): Boolean {
        return (code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) ||
            (code in KeyEvent.KEYCODE_NUMPAD_0..KeyEvent.KEYCODE_NUMPAD_9)
    }

    private fun digitOf(code: Int): Int {
        if (code >= KeyEvent.KEYCODE_NUMPAD_0) return code - KeyEvent.KEYCODE_NUMPAD_0
        return code - KeyEvent.KEYCODE_0
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (panelVisible) {
            hidePanel()
            return
        }
        if (numberInput.visibility == View.VISIBLE) {
            number = ""
            numberInput.visibility = View.GONE
            handler.removeCallbacks(numberJumpTask)
            return
        }
        if (toolbarVisible) {
            hideToolbar()
            return
        }
        val now = System.currentTimeMillis()
        if (now - lastBack < 2000) {
            finish()
            return
        }
        lastBack = now
        Toast.makeText(this, R.string.exit_confirm, Toast.LENGTH_SHORT).show()
    }

    override fun onGroupClick(position: Int) {
        selectGroup(position)
    }

    override fun onGroupLongClick(position: Int) {
        if (position < 0 || position >= groups.size) return
        val group = groups[position]
        if (group === searchGroup) return
        if (group.name == getString(R.string.group_favorites)) return
        val hidden = Store.hiddenGroups(this).contains(group.name)
        Dialogs.groupMenu(this, group.name, hidden, object : Dialogs.GroupListener {
            override fun onToggleHidden() {
                Store.setGroupHidden(this@MainActivity, group.name, !hidden)
                buildGroups()
                groupAdapter.setItems(groups, 0)
                selectGroup(0)
                Toast.makeText(
                    this@MainActivity,
                    if (hidden) R.string.hidden_group else R.string.group_restored,
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
    }

    override fun onGroupFocus(position: Int) {
        if (position == groupIndex) return
        if (position < 0 || position >= groups.size) return
        groupIndex = position
        val group = groups[position]
        currentGroup = group
        val channels = group.channels
        var selected = channels.indexOf(playing)
        if (selected < 0) selected = if (channels.isEmpty()) -1 else 0
        channelIndex = selected
        channelAdapter.setItems(channels, selected)
    }

    override fun onChannelClick(position: Int) {
        playChannel(position)
        if (!isTv) hidePanel()
    }

    override fun onChannelLongClick(position: Int) {
        val group = currentGroup ?: return
        val channel = group.channels[position]
        Dialogs.channelMenu(this, channel, Store.isFavorite(this, channel), object : Dialogs.MenuListener {
            override fun onFavorite() {
                toggleFavorite(channel)
            }

            override fun onLines() {
                Dialogs.lines(this@MainActivity, channel, object : Dialogs.LineListener {
                    override fun onLine(index: Int) {
                        channel.lineIndex = index
                        if (channel === playing) {
                            controller.play(channel)
                            showLoading(channel.name)
                        }
                    }
                })
            }

            override fun onPrograms() {
                Dialogs.programs(this@MainActivity, channel, object : Dialogs.ProgramListener {
                    override fun onCatchup(program: EpgProgram) {
                        selectGroup(indexOfGroup(channel))
                        val position = currentGroup?.channels?.indexOf(channel) ?: -1
                        channelIndex = maxOf(0, position)
                        channelAdapter.setSelected(channelIndex)
                        playing = channel
                        Store.saveLastChannel(this@MainActivity, loadedSource, channel)
                        updateInfo()
                        controller.playCatchup(channel, program)
                        showLoading(program.title)
                    }
                })
            }
        })
    }

    override fun onPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) hideLoading()
        if (toolbarVisible) updateSeekBar()
        updateInfo()
    }

    override fun onError(message: String?) {
        hideLoading()
        Toast.makeText(
            this,
            getString(R.string.play_error) + if (message.isNullOrEmpty()) "" else "：$message",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun applyAspect() {
        if (this::controller.isInitialized) controller.applyAspect(Store.aspect(this))
    }

    override fun onResume() {
        super.onResume()
        immersive()
        applyAspect()
        startDanmakuTicker()
        syncDanmaku()
        if (Store.activeSource(this) == null) {
            if (!loading) showEmpty()
            return
        }
        val source = loadedSource
        if (!loading && (source == null || !sameSource(source) || loadedToken != Store.reloadToken(this) || playlist == null)) {
            reload()
        } else if (playing != null && !controller.isPlaying()) {
            controller.resume()
        }
        if (playing != null) {
            handler.removeCallbacks(clockTask)
            handler.post(clockTask)
        }
    }

    private fun sameSource(source: LiveSource): Boolean {
        val active = Store.activeSource(this) ?: return false
        return active.key() == source.key() && active.url == source.url
    }

    override fun onStop() {
        super.onStop()
        handler.removeCallbacks(clockTask)
        playing?.let { Store.saveLastChannel(this, loadedSource, it) }
        controller.pause()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        controller.release()
        // 退出即停止服务，避免开关开启时残留 8899 端口监听
        LanServer.get().stop()
        super.onDestroy()
    }
}
