package com.prothoughts.app.ui.pages

import android.graphics.drawable.Drawable
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.AppEntry
import com.prothoughts.app.core.InstalledApps
import com.prothoughts.app.core.OverlayRules
import com.prothoughts.app.ui.MATCH
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.SegmentedView
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.box
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.field
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox

class AppsPage(act: MainActivity) : Page(act) {
    override val navTitle = "Apps"

    private var all: List<AppEntry> = emptyList()
    private var shown: List<AppEntry> = emptyList()
    private var query = ""
    private var showSystem = false
    private var loaded = false
    private lateinit var adapter: Adapter
    private lateinit var summary: TextView
    private lateinit var empty: TextView
    private val main = Handler(Looper.getMainLooper())

    override fun build(): View {
        val (root, col) = scaffold(
            "Apps",
            "Per-app overlay rules. Default follows the setting on the Overlay page.",
            scroll = false,
        )

        val bar = ctx.hbox()
        val search = ctx.field("Search apps")
        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString()?.trim()?.lowercase() ?: ""
                filter()
            }
        })
        bar.addView(search, lp(0, 36.dp, 1f))
        bar.addView(ctx.text("System apps", 13f, Palette.TEXT_2), lp(WRAP, WRAP, l = 20.dp, r = 10.dp))
        bar.addView(ToggleView(ctx, false).apply {
            onChange = { on ->
                showSystem = on
                filter()
            }
        }, lp(WRAP, WRAP))
        col.addView(bar, lp(t = 20.dp))

        summary = ctx.text("", 12.5f, Palette.TEXT_2)
        col.addView(summary, lp(t = 12.dp))

        val listFrame = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = box(Palette.SURFACE, Palette.LINE)
        }
        empty = ctx.text("Loading apps", 13f, Palette.TEXT_3).apply {
            gravity = Gravity.CENTER
            setPadding(0, 40.dp, 0, 40.dp)
        }
        adapter = Adapter()
        val list = ListView(ctx).apply {
            this.adapter = this@AppsPage.adapter
            divider = android.graphics.drawable.ColorDrawable(Palette.LINE)
            dividerHeight = 1
            selector = android.graphics.drawable.ColorDrawable(0)
            isVerticalScrollBarEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        listFrame.addView(empty, lp(MATCH, WRAP))
        listFrame.addView(list, lp(MATCH, 0, 1f))
        col.addView(listFrame, lp(MATCH, 0, 1f, t = 12.dp))
        return root
    }

    override fun onShow() {
        updateSummary()
        if (!loaded) {
            loaded = true
            Thread({
                val apps = InstalledApps.load(ctx)
                main.post {
                    all = apps
                    filter()
                }
            }, "pt-apps").apply { isDaemon = true }.start()
        } else {
            adapter.notifyDataSetChanged()
        }
    }

    private fun filter() {
        shown = all.filter { (showSystem || !it.system) && (query.isEmpty() || it.label.lowercase().contains(query) || it.pkg.contains(query)) }
        empty.text = if (all.isEmpty()) "Loading apps" else "No apps match"
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        adapter.notifyDataSetChanged()
        updateSummary()
    }

    private fun updateSummary() {
        if (!::summary.isInitialized) return
        val modeText = if (Prefs.overlayMode == Prefs.OVERLAY_EVERYWHERE) {
            "Overlay mode: every app. Set an app to Hide to keep the overlay out of it."
        } else {
            "Overlay mode: only chosen apps. Set an app to Show to give it the overlay."
        }
        summary.text = if (Prefs.overlayEnabled) modeText else "The overlay is switched off. Rules are kept for when you turn it on."
    }

    private inner class Holder(val root: LinearLayout) {
        val icon = ImageView(ctx)
        val name = ctx.text("", 14f, Palette.TEXT, Type.medium).apply { maxLines = 1 }
        val pkg = ctx.text("", 12f, Palette.TEXT_3).apply { maxLines = 1 }
        val effect = ctx.text("", 12f, Palette.TEXT_2)
        val seg = SegmentedView(ctx, listOf("Default", "Show", "Hide"), 0)
        var entry: AppEntry? = null

        init {
            root.orientation = LinearLayout.HORIZONTAL
            root.gravity = Gravity.CENTER_VERTICAL
            root.setPadding(16.dp, 10.dp, 16.dp, 10.dp)
            root.addView(icon, lp(36.dp, 36.dp, r = 14.dp))
            val col = ctx.vbox()
            col.addView(name)
            col.addView(pkg, lp(t = 2.dp))
            root.addView(col, lp(0, WRAP, 1f))
            root.addView(effect, lp(WRAP, WRAP, l = 12.dp, r = 16.dp))
            root.addView(seg, lp(240.dp, WRAP))
            seg.onSelect = { i ->
                entry?.let {
                    Prefs.setAppRule(it.pkg, i)
                    Prefs.changed()
                    refreshEffect()
                }
            }
        }

        fun bind(e: AppEntry) {
            entry = e
            name.text = e.label
            pkg.text = if (e.vr) "${e.pkg}  /  VR" else e.pkg
            setIcon(e.icon)
            seg.select(Prefs.appRule(e.pkg))
            refreshEffect()
        }

        private fun setIcon(d: Drawable?) {
            icon.setImageDrawable(d)
        }

        fun refreshEffect() {
            val e = entry ?: return
            val text = OverlayRules.describe(e.pkg, ctx.packageName)
            effect.text = text
            effect.setTextColor(if (text == "Overlay shows") Palette.GOOD else Palette.TEXT_3)
        }
    }

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = shown.size
        override fun getItem(position: Int): Any = shown[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val holder: Holder
            val view: View
            if (convertView == null) {
                val row = LinearLayout(ctx)
                holder = Holder(row)
                row.tag = holder
                view = row
            } else {
                view = convertView
                holder = convertView.tag as Holder
            }
            holder.bind(shown[position])
            return view
        }
    }
}
