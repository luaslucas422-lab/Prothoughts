package com.prothoughts.app.ui

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.prothoughts.app.BuildConfig
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.service.ProService
import com.prothoughts.app.stats.LiveStats
import com.prothoughts.app.ui.pages.AppsPage
import com.prothoughts.app.ui.pages.BridgePage
import com.prothoughts.app.ui.pages.DisplayPage
import com.prothoughts.app.ui.pages.NetworkPage
import com.prothoughts.app.ui.pages.OverlayPage
import com.prothoughts.app.ui.pages.OverviewPage
import com.prothoughts.app.ui.pages.SetupPage
import com.prothoughts.app.ui.pages.UpdatesPage
import com.prothoughts.app.update.Updater

abstract class Page(protected val act: MainActivity) {
    abstract val navTitle: String
    private var built: View? = null
    val view: View get() = built ?: build().also { built = it }

    protected abstract fun build(): View
    open fun onShow() {}
    open fun onHide() {}

    protected val ctx: Context get() = act

    /** Page header plus a content column. Returns the root view and the column to fill. */
    protected fun scaffold(title: String, subtitle: String, scroll: Boolean = true): Pair<View, LinearLayout> {
        val col = act.vbox().apply { setPadding(40.dp, 34.dp, 40.dp, 40.dp) }
        col.addView(act.text(title, 24f, Palette.TEXT, Type.medium))
        col.addView(act.text(subtitle, 14f, Palette.TEXT_2), lp(t = 6.dp, b = 12.dp))
        if (!scroll) return col to col
        val sv = ScrollView(act).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(col, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        return sv to col
    }

    protected fun LinearLayout.section(v: View, top: Int = 16.dp) {
        addView(v, lp(t = top))
    }
}

class MainActivity : Activity() {

    private lateinit var content: FrameLayout
    private lateinit var pages: List<Page>
    private val navItems = ArrayList<NavItem>()
    private var current = -1
    private lateinit var railDot: Dot
    private lateinit var railStatus: TextView

    private val bridgeListener: () -> Unit = { refreshRail() }
    private val updateListener: () -> Unit = { refreshRail() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pages = listOf(
            SetupPage(this), OverviewPage(this), OverlayPage(this), AppsPage(this), DisplayPage(this),
            NetworkPage(this), UpdatesPage(this), BridgePage(this),
        )

        val root = hbox().apply {
            gravity = Gravity.TOP
            setBackgroundColor(Palette.BG)
        }
        root.addView(buildRail(), lp(232.dp, MATCH))
        root.addView(View(this).apply { setBackgroundColor(Palette.LINE) }, lp(1, MATCH))
        content = FrameLayout(this)
        root.addView(content, lp(0, MATCH, 1f))
        setContentView(root)

        // First launch, or Full mode that was never connected: open Start here.
        val firstPage = if (!Prefs.setupSeen || (Prefs.setupMode == Prefs.SETUP_FULL && !Prefs.bridgeApproved)) 0 else 1
        show(savedInstanceState?.getInt("page") ?: firstPage)
        ProService.sync(this)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", current)
    }

    override fun onResume() {
        super.onResume()
        LiveStats.start(this)
        Bridge.addListener(bridgeListener)
        Updater.addListener(updateListener)
        if (!Bridge.isConnected && Prefs.bridgeApproved && Prefs.bridgeAutoConnect && Prefs.setupMode == Prefs.SETUP_FULL &&
            Bridge.state != Bridge.State.CONNECTING
        ) {
            Bridge.connectAutoAsync(allowPrompt = false)
        }
        Updater.checkIfDue()
        refreshRail()
        if (current >= 0) pages[current].onShow()
    }

    override fun onPause() {
        if (current >= 0) pages[current].onHide()
        Bridge.removeListener(bridgeListener)
        Updater.removeListener(updateListener)
        LiveStats.stop()
        super.onPause()
    }

    fun show(index: Int) {
        if (index == current) return
        if (current >= 0) pages[current].onHide()
        current = index
        navItems.forEachIndexed { i, n -> n.setActive(i == index) }
        content.removeAllViews()
        content.addView(pages[index].view, FrameLayout.LayoutParams(MATCH, MATCH))
        pages[index].onShow()
    }

    fun go(pageClass: Class<out Page>) {
        val i = pages.indexOfFirst { pageClass.isInstance(it) }
        if (i >= 0) show(i)
    }

    private fun buildRail(): View {
        val rail = vbox().apply {
            setBackgroundColor(Palette.RAIL)
            setPadding(18.dp, 28.dp, 18.dp, 22.dp)
        }
        val brand = vbox().apply { setPadding(10.dp, 0, 0, 0) }
        brand.addView(text("PRO THOUGHTS", 15f, Palette.TEXT, Type.condensed).apply { letterSpacing = 0.16f })
        brand.addView(text("Performance toolkit for Quest", 12f, Palette.TEXT_3), lp(t = 4.dp))
        rail.addView(brand, lp(b = 28.dp))

        pages.forEachIndexed { i, page ->
            val item = NavItem(this, page.navTitle) { show(i) }
            navItems += item
            rail.addView(item, lp(t = 2.dp))
        }

        rail.addView(View(this), lp(MATCH, 0, 1f))

        val foot = vbox().apply {
            background = box(Palette.SURFACE, Palette.LINE)
            setPadding(14.dp, 12.dp, 14.dp, 12.dp)
            isClickable = true
            setOnClickListener { go(BridgePage::class.java) }
        }
        foot.addView(caption("Shell bridge"))
        val row = hbox()
        railDot = Dot(this)
        railStatus = text("--", 13f, Palette.TEXT, Type.medium)
        row.addView(railDot, lp(WRAP, WRAP, r = 8.dp))
        row.addView(railStatus, lp(WRAP, WRAP))
        foot.addView(row, lp(t = 6.dp))
        rail.addView(foot, lp())
        rail.addView(text("Version ${BuildConfig.VERSION_NAME}  /  by calm.chasm", 11f, Palette.TEXT_3), lp(l = 4.dp, t = 12.dp))
        return rail
    }

    private fun refreshRail() {
        val (label, color) = bridgeLabel()
        railStatus.text = label
        railDot.color = color
        navItems.getOrNull(pages.indexOfFirst { it is UpdatesPage })?.setBadge(Updater.state == Updater.State.AVAILABLE)
    }

    companion object {
        fun bridgeLabel(): Pair<String, Int> = when (Bridge.state) {
            Bridge.State.CONNECTED -> "Connected" to Palette.GOOD
            Bridge.State.CONNECTING -> "Connecting" to Palette.ACCENT
            Bridge.State.AWAITING_APPROVAL -> "Approve in headset" to Palette.ACCENT
            Bridge.State.FAILED -> "Not connected" to Palette.BAD
            Bridge.State.DISCONNECTED -> "Not connected" to Palette.TEXT_3
        }
    }
}

/** Navigation entry with a left indicator bar and an optional update badge. */
class NavItem(ctx: Context, title: String, onClick: () -> Unit) : LinearLayout(ctx) {
    private val bar = View(ctx)
    private val label = ctx.text(title, 14f, Palette.TEXT_2, Type.medium)
    private val badge = Dot(ctx).apply {
        color = Palette.ACCENT
        visibility = View.GONE
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        minimumHeight = 40.dp
        isClickable = true
        isFocusable = true
        setPadding(0, 0, 12.dp, 0)
        addView(bar, lp(2.dp, 18.dp, r = 12.dp))
        addView(label, lp(0, WRAP, 1f))
        addView(badge, lp(WRAP, WRAP))
        setOnClickListener { onClick() }
        setActive(false)
    }

    fun setActive(active: Boolean) {
        bar.background = box(if (active) Palette.ACCENT else 0x00000000, 0, 1.dpf)
        label.setTextColor(if (active) Palette.TEXT else Palette.TEXT_2)
        background = android.graphics.drawable.StateListDrawable().apply {
            if (active) {
                addState(intArrayOf(), box(Palette.SURFACE, 0, 5.dpf))
            } else {
                addState(intArrayOf(android.R.attr.state_hovered), box(Palette.HOVER, 0, 5.dpf))
                addState(intArrayOf(android.R.attr.state_pressed), box(Palette.HOVER, 0, 5.dpf))
            }
        }
    }

    fun setBadge(on: Boolean) {
        badge.visibility = if (on) View.VISIBLE else View.GONE
    }
}
