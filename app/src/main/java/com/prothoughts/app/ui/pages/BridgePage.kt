package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.Dot
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.PtButton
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
    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val listener: () -> Unit = { refresh() }

    override fun build(): View {
        val (root, col) = scaffold(
            "Shell bridge",
            "Pro Thoughts talks to the headset's own debugging service to change system settings. This needs a PC once after each restart.",
        )

        // Status and connect
        val card = Card(ctx)
        val head = ctx.hbox()
        dot = Dot(ctx)
        stateText = ctx.text("", 18f, Palette.TEXT, Type.medium)
        head.addView(dot, lp(WRAP, WRAP, r = 10.dp))
        head.addView(stateText, lp(0, WRAP, 1f))
        head.addView(ctx.text("Port", 13f, Palette.TEXT_2), lp(WRAP, WRAP, r = 8.dp))
        port = ctx.field("5555", numeric = true).apply { setText(Prefs.bridgePort.toString()) }
        head.addView(port, lp(96.dp, 36.dp))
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
        col.section(card, 20.dp)

        // Setup steps
        val steps = Card(ctx, "First-time setup", "About two minutes. Steps 2 and 3 are needed again after the headset restarts.")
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
        val p = port.text.toString().toIntOrNull()?.takeIf { it in 1..65535 } ?: 5555
        Prefs.bridgePort = p
        port.setText(p.toString())
        Bridge.connectAsync(p, allowPrompt = true)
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
        refresh()
    }

    override fun onHide() {
        Bridge.removeListener(listener)
    }

    private fun refresh() {
        val (label, color) = MainActivity.bridgeLabel()
        dot.color = color
        stateText.text = label
        errorText.setTextColor(if (Bridge.state == Bridge.State.FAILED) Palette.BAD else Palette.TEXT_2)
        errorText.text = when (Bridge.state) {
            Bridge.State.CONNECTED -> "Pro Thoughts can change overlay and display settings."
            Bridge.State.AWAITING_APPROVAL -> "Look for the \"Allow debugging?\" prompt in the headset and choose Allow."
            Bridge.State.CONNECTING -> "Connecting to 127.0.0.1:${Prefs.bridgePort}"
            Bridge.State.FAILED -> Bridge.lastError ?: "Could not connect."
            Bridge.State.DISCONNECTED -> "Not connected. Follow the setup steps below, then press Connect."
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
