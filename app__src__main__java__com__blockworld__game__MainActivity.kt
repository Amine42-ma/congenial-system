package com.blockworld.game

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var game: GameView
    private lateinit var gr: GameRenderer
    private lateinit var prefs: SharedPreferences
    private lateinit var root: FrameLayout
    private lateinit var hotbar: HotbarView
    private val breakSteps = floatArrayOf(0.4f, 0.24f, 0.12f, 0.05f)
    private lateinit var info: TextView
    private lateinit var targetLabel: TextView
    private lateinit var hud: HudOverlay
    private lateinit var nameLabel: TextView
    private lateinit var downBtn: Button
    private lateinit var modeBtn: Button
    private var overlayView: View? = null
    private val ui = Handler(Looper.getMainLooper())
    private var skipSave = false
    private var showInfo = true
    private var lastJumpDown = 0L

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun shape(color: Int, radiusDp: Int, oval: Boolean): GradientDrawable {
        val g = GradientDrawable()
        if (oval) g.shape = GradientDrawable.OVAL
        g.setColor(color)
        if (!oval) g.cornerRadius = dp(radiusDp).toFloat()
        g.setStroke(dp(1), Color.argb(180, 255, 255, 255))
        return g
    }

    private fun makeButton(text: String): Button {
        val b = Button(this)
        b.text = text
        b.isAllCaps = false
        b.setTextColor(Color.WHITE)
        b.textSize = 14f
        b.background = shape(Color.argb(150, 0, 0, 0), 10, false)
        b.minWidth = 0
        b.minimumWidth = 0
        b.minHeight = 0
        b.minimumHeight = 0
        return b
    }

    private fun makeRound(text: String, sizeDp: Int, textSp: Float): Button {
        val b = makeButton(text)
        b.textSize = textSp
        b.setPadding(0, 0, 0, 0)
        b.background = shape(Color.argb(150, 0, 0, 0), 0, true)
        b.layoutParams = FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
        return b
    }

    private fun makeText(text: String, sp: Float): TextView {
        val t = TextView(this)
        t.text = text
        t.setTextColor(Color.WHITE)
        t.textSize = sp
        t.setShadowLayer(4f, 1f, 1f, Color.BLACK)
        return t
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        hideSystemUi()

        Atlas.load(this)
        SkinModels.init(this)
        prefs = getSharedPreferences("blockworld", Context.MODE_PRIVATE)

        val save = SaveManager.load(this)
        val seed = if (save != null) save.seed else (System.nanoTime().toInt() xor 0x2545F491)
        gr = GameRenderer(seed)
        if (save != null) gr.applySave(save)
        gr.radius = prefs.getInt("radius", 7).coerceIn(3, 12)
        gr.sfx.enabled = prefs.getBoolean("sound", true)
        gr.player.autoJump = prefs.getBoolean("autojump", true)
        showInfo = prefs.getBoolean("info", true)
        gr.creative = prefs.getInt("mode", 0) == 1
        gr.creatures.enabled = prefs.getBoolean("creatures", true)
        gr.creatures.difficulty = prefs.getInt("diff", 1).coerceIn(0, 2)
        gr.holdInterval = breakSteps[prefs.getInt("breakspeed", 1).coerceIn(0, 3)]

        game = GameView(this, gr)
        root = FrameLayout(this)
        root.addView(game, FrameLayout.LayoutParams(-1, -1))
        val overlay = HudOverlay(this)
        hud = overlay
        root.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        game.overlay = overlay
        overlay.showHearts = !gr.creative
        overlay.setHealth(gr.player.health, gr.player.maxHealth, false)
        gr.listener = object : GameListener {
            override fun onHealth(health: Float, hurt: Boolean) {
                ui.post { hud.setHealth(health, gr.player.maxHealth, hurt) }
            }

            override fun onDeath() {
                ui.post { showDeath() }
            }

            override fun onMessage(text: String) {
                ui.post { flash(text) }
            }
        }

        // ---- hotbar ----
        val wdp = resources.displayMetrics.widthPixels / resources.displayMetrics.density
        val slotDp = Math.min(46f, (wdp - 300f) / 9.6f).coerceAtLeast(30f)
        hotbar = HotbarView(this, slotDp)
        loadHotbar()
        hotbar.onSelect = { i -> selectSlot(i, true) }
        val hp = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        hp.bottomMargin = dp(6)
        root.addView(hotbar, hp)

        nameLabel = makeText("", 16f)
        nameLabel.alpha = 0f
        val np = FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL)
        np.bottomMargin = dp(70)
        root.addView(nameLabel, np)

        // ---- info text (top left) ----
        info = makeText("", 12f)
        val ip = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.START)
        ip.topMargin = dp(8)
        ip.leftMargin = dp(10)
        root.addView(info, ip)

        // ---- name and health of the creature in the crosshair (top centre) ----
        targetLabel = makeText("", 15f)
        val tp = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.CENTER_HORIZONTAL)
        tp.topMargin = dp(8)
        root.addView(targetLabel, tp)

        // ---- top right: menu ----
        val menuBtn = makeButton("القائمة")
        val mp = FrameLayout.LayoutParams(-2, dp(40), Gravity.TOP or Gravity.END)
        mp.topMargin = dp(8)
        mp.rightMargin = dp(10)
        menuBtn.setPadding(dp(14), 0, dp(14), 0)
        menuBtn.setOnClickListener { showMenu() }
        root.addView(menuBtn, mp)

        // ---- bottom left: inventory ----
        val invBtn = makeButton("الكتل")
        val vp = FrameLayout.LayoutParams(dp(64), dp(48), Gravity.BOTTOM or Gravity.START)
        vp.bottomMargin = dp(12)
        vp.leftMargin = dp(12)
        invBtn.setOnClickListener { showInventory() }
        root.addView(invBtn, vp)

        // ---- bottom right: jump, mode, fly down ----
        val jump = makeRound("قفز", 84, 17f)
        val jp = FrameLayout.LayoutParams(dp(84), dp(84), Gravity.BOTTOM or Gravity.END)
        jp.bottomMargin = dp(22)
        jp.rightMargin = dp(28)
        jump.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    gr.jump = true
                    // double tap = switch flying on or off
                    if (ev.eventTime - lastJumpDown < 300) setFlying(!gr.player.flying)
                    lastJumpDown = ev.eventTime
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gr.jump = false
            }
            true
        }
        root.addView(jump, jp)

        modeBtn = makeRound("كسر", 58, 15f)
        val mdp = FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM or Gravity.END)
        mdp.bottomMargin = dp(118)
        mdp.rightMargin = dp(41)
        modeBtn.setOnClickListener {
            gr.placeMode = !gr.placeMode
            updateMode()
        }
        root.addView(modeBtn, mdp)

        downBtn = makeRound("نزول", 58, 14f)
        val dnp = FrameLayout.LayoutParams(dp(58), dp(58), Gravity.BOTTOM or Gravity.END)
        dnp.bottomMargin = dp(36)
        dnp.rightMargin = dp(124)
        downBtn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> gr.down = true
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gr.down = false
            }
            true
        }
        downBtn.visibility = if (gr.player.flying) View.VISIBLE else View.GONE
        root.addView(downBtn, dnp)

        setContentView(root)
        selectSlot(hotbar.selected, false)
        updateMode()
    }

    // ---------- hotbar ----------

    private fun loadHotbar() {
        val def = intArrayOf(
            Blk.GRASS, Blk.DIRT, Blk.STONE, Blk.COBBLE, Blk.PLANKS,
            Blk.WOOD, Blk.GLASS, Blk.BRICKS, Blk.GLOW
        )
        for (i in 0 until 9) hotbar.slots[i] = def[i]
        val s = prefs.getString("hotbar", null)
        if (s != null) {
            try {
                val parts = s.split(",")
                if (parts.size == 9) {
                    for (i in 0 until 9) {
                        val b = parts[i].trim().toInt()
                        if (b > 0 && b < Blk.COUNT && b != Blk.WATER && b != Blk.BEDROCK) hotbar.slots[i] = b
                    }
                }
            } catch (e: Exception) {
                // keep the defaults
            }
        }
        hotbar.selected = prefs.getInt("slot", 0).coerceIn(0, 8)
    }

    private fun saveHotbar() {
        val sb = StringBuilder()
        for (i in 0 until 9) {
            if (i > 0) sb.append(',')
            sb.append(hotbar.slots[i])
        }
        prefs.edit().putString("hotbar", sb.toString()).putInt("slot", hotbar.selected).apply()
    }

    private fun selectSlot(i: Int, announce: Boolean) {
        hotbar.selected = i
        hotbar.invalidate()
        gr.selected = hotbar.slots[i]
        if (announce) flash(Blk.name(hotbar.slots[i]))
    }

    private fun flash(text: String) {
        nameLabel.text = text
        nameLabel.animate().cancel()
        nameLabel.alpha = 1f
        nameLabel.animate().alpha(0f).setStartDelay(1100).setDuration(500).start()
    }

    private fun updateMode() {
        if (gr.placeMode) {
            modeBtn.text = "وضع"
            modeBtn.background = shape(Color.argb(200, 30, 120, 40), 0, true)
        } else {
            modeBtn.text = "كسر"
            modeBtn.background = shape(Color.argb(200, 150, 40, 30), 0, true)
        }
    }

    private fun setFlying(on: Boolean) {
        if (on && !gr.creative) {
            flash("الطيران متاح في الوضع الإبداعي فقط")
            return
        }
        gr.player.flying = on
        downBtn.visibility = if (on) View.VISIBLE else View.GONE
        flash(if (on) "الطيران: تشغيل" else "الطيران: إيقاف")
    }

    private fun setMode(creative: Boolean) {
        gr.creative = creative
        game.queueEvent { gr.setCreative(creative) }
        prefs.edit().putInt("mode", if (creative) 1 else 0).apply()
        hud.showHearts = !creative
        hud.postInvalidate()
        if (!creative) downBtn.visibility = View.GONE
        flash(if (creative) "الوضع الإبداعي" else "وضع البقاء")
    }

    private fun showDeath() {
        closeOverlay()
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Color.argb(170, 110, 0, 0))
        frame.setOnClickListener { }

        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.gravity = Gravity.CENTER
        val title = makeText("لقد متّ", 32f)
        title.gravity = Gravity.CENTER
        col.addView(title, LinearLayout.LayoutParams(-2, -2))
        val btn = makeButton("إعادة الظهور")
        btn.textSize = 18f
        btn.setPadding(dp(24), dp(10), dp(24), dp(10))
        btn.setOnClickListener {
            closeOverlay()
            game.queueEvent { gr.respawn() }
        }
        val bp = LinearLayout.LayoutParams(-2, -2)
        bp.topMargin = dp(18)
        col.addView(btn, bp)

        frame.addView(col, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        overlayView = frame
    }

    // ---------- overlays ----------

    private fun closeOverlay() {
        val v = overlayView
        if (v != null) root.removeView(v)
        overlayView = null
        hideSystemUi()
    }

    private fun showInventory() {
        closeOverlay()
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Color.argb(150, 0, 0, 0))
        frame.setOnClickListener { closeOverlay() }

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = shape(Color.argb(235, 24, 28, 36), 14, false)
        panel.setPadding(dp(12), dp(10), dp(12), dp(10))
        panel.setOnClickListener { }

        val title = makeText("اختر كتلة للخانة المحددة", 15f)
        title.gravity = Gravity.CENTER
        panel.addView(title, LinearLayout.LayoutParams(-1, -2))

        val scroll = ScrollView(this)
        val grid = LinearLayout(this)
        grid.orientation = LinearLayout.VERTICAL
        scroll.addView(grid)
        val perRow = 7
        var row = LinearLayout(this)
        for ((n, b) in Blk.PALETTE.withIndex()) {
            if (n % perRow == 0) {
                row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                grid.addView(row)
            }
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER_HORIZONTAL
            cell.setPadding(dp(4), dp(4), dp(4), dp(4))
            val img = ImageView(this)
            img.setImageBitmap(BlockIcons.get(b, dp(52)))
            cell.addView(img, LinearLayout.LayoutParams(dp(52), dp(52)))
            val label = makeText(Blk.name(b), 11f)
            label.gravity = Gravity.CENTER
            cell.addView(label, LinearLayout.LayoutParams(-2, -2))
            cell.setOnClickListener {
                hotbar.slots[hotbar.selected] = b
                selectSlot(hotbar.selected, true)
                saveHotbar()
                closeOverlay()
            }
            row.addView(cell, LinearLayout.LayoutParams(dp(74), -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-2, dp(230)))

        frame.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        overlayView = frame
    }

    private fun rowParams(): LinearLayout.LayoutParams {
        val lp = LinearLayout.LayoutParams(0, dp(42), 1f)
        lp.setMargins(dp(3), dp(3), dp(3), dp(3))
        return lp
    }

    private fun newRow(): LinearLayout {
        val r = LinearLayout(this)
        r.orientation = LinearLayout.HORIZONTAL
        return r
    }

    private fun toggleBtn(label: String, getter: () -> Boolean, setter: (Boolean) -> Unit): Button {
        val b = makeButton("")
        val refresh = {
            b.text = label + ": " + (if (getter()) "تشغيل" else "إيقاف")
        }
        refresh()
        b.setOnClickListener {
            setter(!getter())
            refresh()
        }
        return b
    }

    private fun timeLabel(): String {
        val t = gr.timeOfDay * 24f
        val h = t.toInt()
        val m = ((t - h) * 60f).toInt()
        return "الوقت " + (if (h < 10) "0" else "") + h + ":" + (if (m < 10) "0" else "") + m
    }

    private fun showMenu() {
        closeOverlay()
        val frame = FrameLayout(this)
        frame.setBackgroundColor(Color.argb(150, 0, 0, 0))
        frame.setOnClickListener { closeOverlay() }

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = shape(Color.argb(235, 24, 28, 36), 14, false)
        panel.setPadding(dp(14), dp(10), dp(14), dp(10))
        panel.setOnClickListener { }

        val title = makeText("الإعدادات", 17f)
        title.gravity = Gravity.CENTER
        panel.addView(title, LinearLayout.LayoutParams(-1, -2))

        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL

        // view distance
        val lbl = makeText("مسافة الرؤية: " + gr.radius, 14f)
        box.addView(lbl, LinearLayout.LayoutParams(-1, -2))
        val seek = SeekBar(this)
        seek.max = 9
        seek.progress = gr.radius - 3
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                gr.radius = p + 3
                lbl.text = "مسافة الرؤية: " + (p + 3)
                prefs.edit().putInt("radius", p + 3).apply()
            }

            override fun onStartTrackingTouch(s: SeekBar?) {}

            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        box.addView(seek, LinearLayout.LayoutParams(-1, -2))

        val r1 = newRow()
        r1.addView(toggleBtn("الطيران", { gr.player.flying }, { v -> setFlying(v) }), rowParams())
        r1.addView(toggleBtn("القفز التلقائي", { gr.player.autoJump }, { v ->
            gr.player.autoJump = v
            prefs.edit().putBoolean("autojump", v).apply()
        }), rowParams())
        box.addView(r1)

        val r2 = newRow()
        r2.addView(toggleBtn("حركة الوقت", { !gr.timeFrozen }, { v -> gr.timeFrozen = !v }), rowParams())
        r2.addView(toggleBtn("الصوت", { gr.sfx.enabled }, { v ->
            gr.sfx.enabled = v
            prefs.edit().putBoolean("sound", v).apply()
        }), rowParams())
        r2.addView(toggleBtn("المعلومات", { showInfo }, { v ->
            showInfo = v
            prefs.edit().putBoolean("info", v).apply()
        }), rowParams())
        box.addView(r2)

        val r2b = newRow()
        val modeB = makeButton("")
        val refreshMode = { modeB.text = "الوضع: " + (if (gr.creative) "إبداعي" else "بقاء") }
        refreshMode()
        modeB.setOnClickListener {
            setMode(!gr.creative)
            refreshMode()
        }
        r2b.addView(modeB, rowParams())
        r2b.addView(toggleBtn("المخلوقات", { gr.creatures.enabled }, { v ->
            gr.creatures.enabled = v
            prefs.edit().putBoolean("creatures", v).apply()
        }), rowParams())
        val diffB = makeButton("")
        val diffNames = arrayOf("سلمي", "عادي", "صعب")
        val refreshDiff = { diffB.text = "الصعوبة: " + diffNames[gr.creatures.difficulty] }
        refreshDiff()
        diffB.setOnClickListener {
            val nd = (gr.creatures.difficulty + 1) % 3
            gr.creatures.difficulty = nd
            prefs.edit().putInt("diff", nd).apply()
            refreshDiff()
        }
        r2b.addView(diffB, rowParams())
        box.addView(r2b)

        val r2c = newRow()
        val breakB = makeButton("")
        val breakNames = arrayOf("بطيء", "عادي", "سريع", "فوري")
        val refreshBreak = { breakB.text = "سرعة الكسر: " + breakNames[prefs.getInt("breakspeed", 1).coerceIn(0, 3)] }
        refreshBreak()
        breakB.setOnClickListener {
            val nb = (prefs.getInt("breakspeed", 1).coerceIn(0, 3) + 1) % 4
            prefs.edit().putInt("breakspeed", nb).apply()
            gr.holdInterval = breakSteps[nb]
            refreshBreak()
        }
        r2c.addView(breakB, rowParams())
        box.addView(r2c)

        val timeLbl = makeText("ضبط الوقت", 14f)
        box.addView(timeLbl, LinearLayout.LayoutParams(-1, -2))
        val r3 = newRow()
        val presets = arrayOf("صباح", "ظهر", "غروب", "ليل")
        val values = floatArrayOf(0.27f, 0.50f, 0.72f, 0.0f)
        for (i in 0 until 4) {
            val b = makeButton(presets[i])
            b.setOnClickListener { gr.timeOfDay = values[i] }
            r3.addView(b, rowParams())
        }
        box.addView(r3)

        val r4 = newRow()
        val nw = makeButton("عالم جديد")
        var armed = false
        nw.setOnClickListener {
            if (!armed) {
                armed = true
                nw.text = "اضغط للتأكيد"
            } else {
                skipSave = true
                SaveManager.delete(this)
                recreate()
            }
        }
        r4.addView(nw, rowParams())
        val close = makeButton("إغلاق")
        close.setOnClickListener { closeOverlay() }
        r4.addView(close, rowParams())
        box.addView(r4)

        val scroll = ScrollView(this)
        scroll.addView(box)
        panel.addView(scroll, LinearLayout.LayoutParams(dp(430), dp(250)))

        frame.addView(panel, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
        root.addView(frame, FrameLayout.LayoutParams(-1, -1))
        overlayView = frame
    }

    // ---------- lifecycle ----------

    private val tick = object : Runnable {
        override fun run() {
            if (showInfo) {
                val p = gr.player
                info.text = "FPS " + gr.fps + "   X " + p.x.toInt() + "  Y " + p.y.toInt() + "  Z " + p.z.toInt() + "   " + timeLabel() + "   C " + gr.creatures.count
                info.visibility = View.VISIBLE
            } else {
                info.visibility = View.GONE
            }
            targetLabel.text = gr.targetInfo
            ui.postDelayed(this, 250)
        }
    }

    @Suppress("DEPRECATION")
    private fun hideSystemUi() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            )
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (gr.dead) return
        if (overlayView != null) closeOverlay() else super.onBackPressed()
    }

    override fun onResume() {
        super.onResume()
        hideSystemUi()
        game.onResume()
        ui.post(tick)
    }

    override fun onPause() {
        ui.removeCallbacks(tick)
        gr.jump = false
        gr.down = false
        gr.holdAction = false
        game.onPause()
        saveHotbar()
        if (!skipSave) SaveManager.save(this, gr)
        super.onPause()
    }

    override fun onDestroy() {
        gr.stopWorker()
        super.onDestroy()
    }
}
