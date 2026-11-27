package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.adb.PairingPortFinder
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.Dot
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.SegmentedView
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.box
import com.prothoughts.app.ui.caption
import com.prothoughts.app.ui.code
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.field
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.settingRow
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class BridgePage(act: MainActivity) : Page(act) {
    override val navTitle = "Shell bridge"

    private lateinit var dot: Dot
    private lateinit var stateText: TextView
    private lateinit var errorText: TextView
    private lateinit var port: EditText
    private lateinit var connect: PtButton
    private lateinit var disconnect: PtButton
    private lateinit var test: PtButton
    private lateinit var testResult: TextView
    private lateinit var log: LinearLayout
    private lateinit var mode: SegmentedView
    private lateinit var portRow: LinearLayout
    private lateinit var headsetSteps: View
    private lateinit var pcSteps: View
    private lateinit var pairCode: EditText
    private lateinit var pairPort: EditText
    private lateinit var pairButton: PtButton
    private lateinit var pairNote: TextView
    private var finder: PairingPortFinder? = null
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val listener: () -> Unit = { refresh() }

    override fun build(): View {
        val (root, col) = scaffold(
            "Shell bridge",
            "Pro Thoughts talks to the headset's own debugging service to change system settings. Pair it once on the headset and it runs on its own from then on.",
        )

        mode = SegmentedView(ctx, listOf("This headset only", "With a PC"), Prefs.bridgeMode, equal = false)
        mode.onSelect = { i ->
            if (Prefs.bridgeMode != i) Bridge.disconnect()
            Prefs.bridgeMode = i
            refresh()
        }
        col.section(ctx.hbox().apply { addView(mode, lp(WRAP, WRAP)) }, 20.dp)

        // Status and connect
        val card = Card(ctx)
        val head = ctx.hbox()
        dot = Dot(ctx)
        stateText = ctx.text("", 18f, Palette.TEXT, Type.medium)
        head.addView(dot, lp(WRAP, WRAP, r = 10.dp))
        head.addView(stateText, lp(0, WRAP, 1f))
        portRow = ctx.hbox()
        portRow.addView(ctx.text("Port", 13f, Palette.TEXT_2), lp(WRAP, WRAP, r = 8.dp))
        port = ctx.field("5555", numeric = true).apply { setText(Prefs.bridgePort.toString()) }
        portRow.addView(port, lp(96.dp, 36.dp))
        head.addView(portRow, lp(WRAP, WRAP))
        card.add(head)
        errorText = ctx.text("", 13f, Palette.TEXT_2)
        card.add(errorText, 10.dp)

        val buttons = ctx.hbox()
        connect = PtButton(ctx, "Connect", PtButton.Kind.PRIMARY) { doConnect() }
        disconnect = PtButton(ctx, "Disconnect") { Bridge.disconnect() }
        test = PtButton(ctx, "Test") { doTest() }
        buttons.addView(connect, lp(WRAP, WRAP))
        buttons.addView(disconnect, lp(WRAP, WRAP, l = 8.dp))
        buttons.addView(test, lp(WRAP, WRAP, l = 8.dp))
        testResult = ctx.text("", 12.5f, Palette.TEXT_2, Type.mono)
        buttons.addView(testResult, lp(0, WRAP, 1f, l = 16.dp))
        card.add(buttons, 16.dp)

        val auto = ToggleView(ctx, Prefs.bridgeAutoConnect).apply { onChange = { on -> Prefs.bridgeAutoConnect = on } }
        card.add(
            ctx.settingRow(
                "Connect automatically",
                "Reconnects in the background once you have approved Pro Thoughts.",
                auto,
            ),
            16.dp,
        )
        col.section(card)

        // Setup on the headset alone
        val hs = Card(ctx, "Pair this headset", "One time, about two minutes. No PC or cable.")
        hs.add(
            step(
                1, "Turn on developer mode",
                "In the Meta Horizon app on your phone: Devices, your headset, Headset settings, Developer mode.",
            ),
            18.dp,
        )
        hs.add(
            step(
                2, "Turn on Wireless debugging",
                "In the headset open Settings, System, Developer and switch on Wireless debugging. " +
                    "Allow it on this network and tick Always allow.",
            ),
            16.dp,
        )
        hs.add(
            step(
                3, "Show a pairing code",
                "Tap Wireless debugging, then Pair device with pairing code. Keep that window open next to Pro Thoughts.",
            ),
            16.dp,
        )
        pairCode = ctx.field("6-digit code", numeric = true)
        pairPort = ctx.field("Port", numeric = true)
        pairButton = PtButton(ctx, "Pair", PtButton.Kind.PRIMARY) { doPair() }
        val pairRow = ctx.hbox().apply {
            addView(pairCode, lp(150.dp, 36.dp))
            addView(pairPort, lp(110.dp, 36.dp, l = 8.dp))
            addView(pairButton, lp(WRAP, WRAP, l = 8.dp))
        }
        pairNote = ctx.text("", 12.5f, Palette.TEXT_2)
        val pairCol = ctx.vbox().apply {
            addView(pairRow, lp(WRAP, WRAP))
            addView(pairNote, lp(t = 8.dp))
        }
        hs.add(step(4, "Enter the code here", "The port fills in by itself while the pairing window is open.", pairCol), 16.dp)
        hs.add(
            ctx.text(
                "After pairing, Pro Thoughts switches Wireless debugging back on by itself after a restart, reconnects " +
                    "and re-applies your settings. Keep the headset on the same Wi-Fi network.",
                12.5f, Palette.TEXT_3,
            ),
            18.dp,
        )
        headsetSteps = hs
        col.section(hs)

        // Setup with a PC
        val steps = Card(ctx, "Set up with a PC", "For headsets without Wireless debugging. Steps 2 and 3 are needed again after each restart.")
        steps.add(
            step(
                1, "Turn on developer mode",
                "In the Meta Horizon app on your phone: Devices, your headset, Headset settings, Developer mode.",
            ),
            18.dp,
        )
        steps.add(
            step(
                2, "Open the debugging port from a PC",
                "Plug the headset into a PC with a USB cable, allow USB debugging in the headset, then run:",
                ctx.code("adb tcpip 5555"),
            ),
            16.dp,
        )
        steps.add(
            step(
                3, "Connect and allow",
                "Unplug if you like, press Connect above and choose Allow in the headset prompt. Tick " +
                    "\"Always allow\" so you are not asked again. The prompt should show this fingerprint:",
                ctx.code(Bridge.keyFingerprint()),
            ),
            16.dp,
        )
        pcSteps = steps
        col.section(steps)

        // Command log
        val logCard = Card(ctx, "Activity", "The last commands Pro Thoughts sent to the headset.", PtButton(ctx, "Clear") { Bridge.clearLog() })
        log = ctx.vbox()
        logCard.add(log, 14.dp)
        col.section(logCard)
        return root
    }

    private fun step(n: Int, title: String, body: String, extra: View? = null): View = ctx.hbox().apply {
        gravity = android.view.Gravity.TOP
        val num = ctx.text(n.toString(), 13f, Palette.ACCENT, Type.medium).apply {
            gravity = android.view.Gravity.CENTER
            background = box(Palette.ACCENT_SOFT, Palette.ACCENT_LINE, 13.dp.toFloat())
        }
        addView(num, lp(26.dp, 26.dp, r = 14.dp))
        val col = ctx.vbox()
        col.addView(ctx.text(title, 14f, Palette.TEXT, Type.medium))
        col.addView(ctx.text(body, 13f, Palette.TEXT_2), lp(t = 4.dp))
        if (extra != null) col.addView(extra, lp(WRAP, WRAP, t = 8.dp))
        addView(col, lp(0, WRAP, 1f))
    }

    private fun doConnect() {
        if (Prefs.bridgeMode == Prefs.BRIDGE_PC) {
            val p = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: 5555
            Prefs.bridgePort = p
            port.setText(p.toString())
        }
        Bridge.connectAutoAsync(allowPrompt = true)
    }

    private fun doPair() {
        val code = pairCode.text.toString().trim()
        val p = pairPort.text.toString().toIntOrNull()
        if (code.length != 6) {
            pairNote.text = "Enter the 6-digit code shown in the pairing window."
            pairNote.setTextColor(Palette.WARN)
            return
        }
        if (p == null || p !in 1..65535) {
            pairNote.text = "No port yet. Keep the pairing window open, or type the port shown under the code."
            pairNote.setTextColor(Palette.WARN)
            return
        }
        pairNote.text = "Pairing"
        pairNote.setTextColor(Palette.TEXT_2)
        pairButton.isEnabled = false
        Bridge.pairAsync(p, code) { ok ->
            pairButton.isEnabled = true
            pairCode.setText("")
            pairNote.text = if (ok) "Paired and connected." else (Bridge.lastError ?: "Pairing failed.")
            pairNote.setTextColor(if (ok) Palette.GOOD else Palette.BAD)
            if (ok) {
                mode.select(Prefs.BRIDGE_HEADSET)
                refresh()
            }
        }
    }

    private fun doTest() {
        testResult.text = "Running"
        Bridge.runAsync("getprop ro.product.model; getprop ro.build.version.release") { r ->
            testResult.text = r?.output?.lines()?.filter { it.isNotBlank() }?.let { "Model ${it.getOrNull(0)}, Android ${it.getOrNull(1)}" }
                ?: "No response"
        }
    }

    override fun onShow() {
        Bridge.addListener(listener)
        if (finder == null) {
            finder = PairingPortFinder(ctx) { found ->
                pairPort.setText(found.toString())
                if (pairNote.text.isNullOrEmpty() || pairNote.currentTextColor == Palette.WARN) {
                    pairNote.text = "Found the pairing window on port $found."
                    pairNote.setTextColor(Palette.TEXT_2)
                }
            }
        }
        if (Bridge.headsetModeSupported) finder?.start()
        refresh()
    }

    override fun onHide() {
        Bridge.removeListener(listener)
        finder?.stop()
    }

    private fun refresh() {
        val headset = Prefs.bridgeMode == Prefs.BRIDGE_HEADSET
        mode.select(Prefs.bridgeMode)
        headsetSteps.visibility = if (headset) View.VISIBLE else View.GONE
        pcSteps.visibility = if (headset) View.GONE else View.VISIBLE
        portRow.visibility = if (headset) View.GONE else View.VISIBLE
        val (label, color) = MainActivity.bridgeLabel()
        dot.color = color
        stateText.text = label
        errorText.setTextColor(if (Bridge.state == Bridge.State.FAILED) Palette.BAD else Palette.TEXT_2)
        errorText.text = when (Bridge.state) {
            Bridge.State.CONNECTED -> when {
                !headset -> "Pro Thoughts can change overlay and display settings."
                Bridge.canWriteSecureSettings() -> "Running on its own. It reconnects by itself after a restart."
                else -> "Connected. After a restart, turn Wireless debugging back on to reconnect."
            }
            Bridge.State.AWAITING_APPROVAL -> "Look for the \"Allow debugging?\" prompt in the headset and choose Allow."
            Bridge.State.CONNECTING -> if (headset) "Connecting over Wireless debugging" else "Connecting to 127.0.0.1:${Prefs.bridgePort}"
            Bridge.State.FAILED -> Bridge.lastError ?: "Could not connect."
            Bridge.State.DISCONNECTED -> when {
                headset && !Prefs.wirelessPaired -> "Not paired yet. Follow the steps below."
                else -> "Not connected. Press Connect."
            }
        }
        val busy = Bridge.state == Bridge.State.CONNECTING || Bridge.state == Bridge.State.AWAITING_APPROVAL
        connect.isEnabled = !Bridge.isConnected && !busy
        disconnect.isEnabled = Bridge.isConnected
        test.isEnabled = Bridge.isConnected

        log.removeAllViews()
        val entries = Bridge.logEntries()
        if (entries.isEmpty()) {
            log.addView(ctx.text("Nothing yet.", 12.5f, Palette.TEXT_3))
        }
        entries.take(20).forEach { e ->
            val row = ctx.vbox().apply { setPadding(0, 6.dp, 0, 6.dp) }
            val head = ctx.hbox()
            head.addView(ctx.text(timeFormat.format(Date(e.time)), 12f, Palette.TEXT_3, Type.mono), lp(WRAP, WRAP, r = 12.dp))
            head.addView(
                ctx.text(if (e.code == 0) "ok" else "exit ${e.code}", 12f, if (e.code == 0) Palette.GOOD else Palette.BAD, Type.mono),
                lp(WRAP, WRAP, r = 12.dp),
            )
            head.addView(ctx.text(e.command.take(160), 12f, Palette.TEXT_2, Type.mono).apply { maxLines = 2 }, lp(0, WRAP, 1f))
            row.addView(head)
            log.addView(row)
        }
        if (entries.isNotEmpty()) log.addView(ctx.caption("Newest first"), lp(t = 8.dp))
    }
}
