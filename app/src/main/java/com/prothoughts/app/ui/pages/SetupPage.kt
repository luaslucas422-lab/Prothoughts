package com.prothoughts.app.ui.pages

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.adb.PortFinder
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.core.ForegroundApp
import com.prothoughts.app.core.MetricsHud
import com.prothoughts.app.core.SystemScreens
import com.prothoughts.app.service.ProService
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.box
import com.prothoughts.app.ui.columns
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.dpf
import com.prothoughts.app.ui.field
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.line
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.spf
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox

/** First screen: a short, plain checklist that ticks itself off. */
class SetupPage(act: MainActivity) : Page(act) {
    override val navTitle = "Start here"

    private lateinit var fullTile: ChoiceTile
    private lateinit var basicTile: ChoiceTile
    private lateinit var fullSteps: LinearLayout
    private lateinit var basicSteps: LinearLayout
    private val checks = ArrayList<() -> Unit>()

    private lateinit var pairCode: EditText
    private lateinit var pairPort: EditText
    private lateinit var pairNote: TextView
    private lateinit var pairButton: PtButton
    private var finder: PortFinder? = null
    private val overlayToggles = ArrayList<ToggleView>()

    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 2000)
        }
    }
    private val bridgeListener: () -> Unit = { refresh() }

    override fun build(): View {
        val (root, col) = scaffold(
            "Start here",
            "A few simple steps. Each one ticks itself off when it is done, so you always know what is next.",
        )

        col.section(act.caption2("1. Pick how you want to use it"), 20.dp)
        fullTile = ChoiceTile(
            ctx, "Full", "Everything: overlay rules per app, FPS, graphics and resolution.",
            "Needs developer mode",
        ) { choose(Prefs.SETUP_FULL) }
        basicTile = ChoiceTile(
            ctx, "Basic", "The overlay, battery and network readings.",
            "No developer mode needed",
        ) { choose(Prefs.SETUP_BASIC) }
        col.section(ctx.columns(12.dp, fullTile, basicTile), 10.dp)

        col.section(act.caption2("2. Follow the steps"), 28.dp)
        fullSteps = buildFull()
        basicSteps = buildBasic()
        col.section(fullSteps, 10.dp)
        col.section(basicSteps, 10.dp)
        return root
    }

    private fun Context.caption2(s: String) = text(s, 15f, Palette.TEXT, Type.medium)

    private fun choose(mode: Int) {
        Prefs.setupMode = mode
        Prefs.bridgeMode = Prefs.BRIDGE_HEADSET
        Prefs.changed()
        refresh()
    }

    // ------------------------------------------------------------------ Full

    private fun buildFull(): LinearLayout {
        val card = Card(ctx)
        addStep(
            card,
            "Developer mode",
            "On your phone, open the Meta Horizon app. Go to Menu, Devices, your headset, Headset settings and turn on " +
                "Developer mode, then restart the headset. There is no switch for it inside the headset: if you can see " +
                "Settings, System, Developer, it is on. If you installed Pro Thoughts yourself, this is already done.",
            done = { SystemScreens.developerModeOn(ctx) || Bridge.isConnected },
            todoText = "Not detected yet",
        )
        addStep(
            card,
            "Get OVR Metrics Tool",
            "Free app from Meta that draws the FPS overlay inside games.",
            done = { MetricsHud.isInstalled(ctx) },
            action = PtButton(ctx, "Open Store page") { MetricsHud.openStorePage(ctx) },
        )
        addStep(
            card,
            "Turn on Wireless debugging",
            "In the headset: Settings, System, Developer, Wireless debugging. Switch it on and choose Always allow. " +
                "The button below tries to open it for you. If it only shows a small Allow window, choose Allow.",
            done = { Bridge.isConnected || Prefs.wirelessPaired || wirelessOn() },
            action = PtButton(ctx, "Open it for me") {
                if (!SystemScreens.openWirelessDebugging(ctx)) toast("Open Settings, System, Developer yourself.")
            },
        )

        pairCode = ctx.field("6 numbers", numeric = true)
        pairPort = ctx.field("Port", numeric = true)
        pairButton = PtButton(ctx, "Pair", PtButton.Kind.PRIMARY) { pair() }
        pairNote = ctx.text("", 12.5f, Palette.TEXT_2)
        val pairBox = ctx.vbox().apply {
            addView(
                ctx.hbox().apply {
                    addView(pairCode, lp(150.dp, 36.dp))
                    addView(pairPort, lp(100.dp, 36.dp, l = 8.dp))
                    addView(pairButton, lp(WRAP, WRAP, l = 8.dp))
                },
                lp(WRAP, WRAP),
            )
            addView(pairNote, lp(t = 8.dp))
        }
        addStep(
            card,
            "Pair Pro Thoughts",
            "In Wireless debugging, tap Pair device with pairing code. Leave that window open next to this one and " +
                "type the 6 numbers here. The port fills in by itself.",
            done = { Bridge.isConnected && Prefs.bridgeMode == Prefs.BRIDGE_HEADSET },
            extra = pairBox,
        )
        addStep(
            card,
            "Turn on the overlay",
            "That is it. Put on a game and the FPS readout appears. Change what it shows on the Overlay page.",
            done = { Prefs.overlayEnabled },
            action = overlayToggle(),
        )

        val stuck = ctx.hbox().apply {
            addView(
                ctx.text(
                    "Stuck on Wireless debugging? Some headsets do not show it. You can connect with a PC instead.",
                    12.5f, Palette.TEXT_3,
                ),
                lp(0, WRAP, 1f),
            )
            addView(
                PtButton(ctx, "Use a PC") {
                    Prefs.bridgeMode = Prefs.BRIDGE_PC
                    act.go(BridgePage::class.java)
                },
                lp(WRAP, WRAP, l = 12.dp),
            )
        }
        card.add(ctx.line(), 18.dp)
        card.add(stuck, 14.dp)
        return card
    }

    // ----------------------------------------------------------------- Basic

    private fun buildBasic(): LinearLayout {
        val card = Card(ctx)
        addStep(
            card,
            "Get OVR Metrics Tool",
            "Free app from Meta that draws the FPS overlay inside games.",
            done = { MetricsHud.isInstalled(ctx) },
            action = PtButton(ctx, "Open Store page") { MetricsHud.openStorePage(ctx) },
        )
        addStep(
            card,
            "Turn on the overlay",
            "Pro Thoughts tells OVR Metrics Tool to show it. Put on a game to check.",
            done = { Prefs.overlayEnabled },
            action = overlayToggle(),
        )
        addStep(
            card,
            "If it does not show up",
            "Open OVR Metrics Tool, switch on Enable Persistent Overlay, then restart the headset once.",
            done = { false },
            todoText = "Only if needed",
            action = PtButton(ctx, "Open OVR Metrics Tool") {
                if (!MetricsHud.openApp(ctx)) toast("Install OVR Metrics Tool first.")
            },
        )
        addStep(
            card,
            "Optional: per-app rules",
            "To hide the overlay in some apps, Pro Thoughts needs to see which app is open. Find Pro Thoughts in the " +
                "list and allow it. Not every headset shows this screen.",
            done = { ForegroundApp.hasUsageAccess(ctx) },
            todoText = "Optional",
            action = PtButton(ctx, "Allow app access") {
                if (!SystemScreens.openUsageAccess(ctx)) toast("This headset does not show that screen.")
            },
        )
        card.add(ctx.line(), 18.dp)
        card.add(
            ctx.text(
                "Basic mode cannot change FPS, graphics or resolution, because the headset only allows that with " +
                    "developer mode. Battery and Network pages work fully.",
                12.5f, Palette.TEXT_3,
            ),
            14.dp,
        )
        return card
    }

    // ---------------------------------------------------------------- shared

    private fun overlayToggle(): ToggleView = ToggleView(ctx, Prefs.overlayEnabled).apply {
        overlayToggles += this
        onChange = { on ->
            Prefs.overlayEnabled = on
            Prefs.changed()
            ProService.sync(ctx)
            refresh()
        }
    }

    private fun addStep(
        card: Card,
        title: String,
        body: String,
        done: () -> Boolean,
        todoText: String = "To do",
        action: View? = null,
        extra: View? = null,
    ) {
        val number = card.body.childCount + 1
        val badge = StepBadge(ctx, number)
        val status = ctx.text("", 12f, Palette.TEXT_3, Type.medium)
        val row = ctx.hbox().apply {
            gravity = Gravity.TOP
            setPadding(0, if (number == 1) 0 else 18.dp, 0, 0)
        }
        row.addView(badge, lp(28.dp, 28.dp, r = 16.dp))
        val col = ctx.vbox()
        val head = ctx.hbox()
        head.addView(ctx.text(title, 15f, Palette.TEXT, Type.medium), lp(0, WRAP, 1f))
        head.addView(status, lp(WRAP, WRAP, l = 12.dp))
        col.addView(head)
        col.addView(ctx.text(body, 13f, Palette.TEXT_2), lp(t = 4.dp))
        if (action != null) col.addView(action, lp(WRAP, WRAP, t = 10.dp))
        if (extra != null) col.addView(extra, lp(t = 10.dp))
        row.addView(col, lp(0, WRAP, 1f))
        card.body.addView(row, lp())
        checks += {
            val ok = done()
            badge.done = ok
            status.text = if (ok) "Done" else todoText
            status.setTextColor(if (ok) Palette.GOOD else Palette.TEXT_3)
        }
    }

    private fun wirelessOn(): Boolean = try {
        android.provider.Settings.Global.getInt(ctx.contentResolver, "adb_wifi_enabled", 0) == 1
    } catch (e: Exception) {
        false
    }

    private fun pair() {
        val code = pairCode.text.toString().trim()
        val p = pairPort.text.toString().toIntOrNull()
        if (code.length != 6) {
            say("Type the 6 numbers from the pairing window.", Palette.WARN)
            return
        }
        if (p == null) {
            say("Waiting for the port. Keep the pairing window open, or type the port shown under the numbers.", Palette.WARN)
            return
        }
        say("Pairing", Palette.TEXT_2)
        pairButton.isEnabled = false
        Bridge.pairAsync(p, code) { ok ->
            pairButton.isEnabled = true
            pairCode.setText("")
            if (ok) say("Paired. Pro Thoughts now reconnects by itself, even after a restart.", Palette.GOOD)
            else say(Bridge.lastError ?: "Pairing failed. Open a new pairing code and try again.", Palette.BAD)
            refresh()
        }
    }

    private fun say(t: String, color: Int) {
        pairNote.text = t
        pairNote.setTextColor(color)
    }

    private fun toast(t: String) = android.widget.Toast.makeText(ctx, t, android.widget.Toast.LENGTH_LONG).show()

    private fun refresh() {
        val full = Prefs.setupMode == Prefs.SETUP_FULL
        fullTile.picked = full
        basicTile.picked = !full
        fullSteps.visibility = if (full) View.VISIBLE else View.GONE
        basicSteps.visibility = if (full) View.GONE else View.VISIBLE
        overlayToggles.forEach { it.setChecked(Prefs.overlayEnabled, animate = false) }
        checks.forEach { it() }
    }

    override fun onShow() {
        Prefs.setupSeen = true
        Bridge.addListener(bridgeListener)
        if (finder == null) {
            finder = PortFinder(ctx) { found ->
                pairPort.setText(found.toString())
                if (pairNote.currentTextColor != Palette.GOOD) say("Found the pairing window.", Palette.TEXT_2)
            }
        }
        if (Bridge.headsetModeSupported) finder?.start()
        handler.post(poll)
    }

    override fun onHide() {
        Bridge.removeListener(bridgeListener)
        finder?.stop()
        handler.removeCallbacks(poll)
    }
}

/** Large selectable option. */
private class ChoiceTile(ctx: Context, title: String, body: String, tag: String, onPick: () -> Unit) : LinearLayout(ctx) {
    var picked = false
        set(v) {
            field = v
            background = box(if (v) Palette.ACCENT_SOFT else Palette.SURFACE, if (v) Palette.ACCENT_LINE else Palette.LINE)
            titleView.setTextColor(if (v) Palette.ACCENT else Palette.TEXT)
        }
    private val titleView = ctx.text(title, 17f, Palette.TEXT, Type.medium)

    init {
        orientation = VERTICAL
        setPadding(20.dp, 18.dp, 20.dp, 18.dp)
        isClickable = true
        isFocusable = true
        addView(titleView)
        addView(ctx.text(body, 13f, Palette.TEXT_2), lp(t = 6.dp))
        addView(ctx.text(tag, 12f, Palette.TEXT_3, Type.medium), lp(t = 10.dp))
        setOnClickListener { onPick() }
        picked = false
    }
}

/** Step number in a circle, or a drawn check mark once the step is done. */
private class StepBadge(ctx: Context, private val number: Int) : View(ctx) {
    var done = false
        set(v) {
            if (field != v) {
                field = v
                invalidate()
            }
        }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    override fun onDraw(canvas: Canvas) {
        val r = width / 2f
        if (done) {
            p.style = Paint.Style.FILL
            p.color = Palette.GOOD
            canvas.drawCircle(r, r, r, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2.2f.dpf
            p.strokeCap = Paint.Cap.ROUND
            p.strokeJoin = Paint.Join.ROUND
            p.color = Palette.BG
            path.reset()
            path.moveTo(r * 0.55f, r * 1.02f)
            path.lineTo(r * 0.88f, r * 1.34f)
            path.lineTo(r * 1.45f, r * 0.70f)
            canvas.drawPath(path, p)
        } else {
            p.style = Paint.Style.FILL
            p.color = Palette.SURFACE_2
            canvas.drawCircle(r, r, r, p)
            p.style = Paint.Style.STROKE
            p.strokeWidth = 1f
            p.color = Palette.LINE_STRONG
            canvas.drawCircle(r, r, r - 0.5f, p)
            p.style = Paint.Style.FILL
            p.color = Palette.TEXT_2
            p.textSize = 13.spf
            p.typeface = Type.medium
            p.textAlign = Paint.Align.CENTER
            canvas.drawText(number.toString(), r, r - (p.descent() + p.ascent()) / 2f, p)
        }
    }
}
