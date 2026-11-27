package com.prothoughts.app.ui.pages

import android.view.View
import android.widget.TextView
import com.prothoughts.app.BuildConfig
import com.prothoughts.app.Prefs
import com.prothoughts.app.core.Bridge
import com.prothoughts.app.ui.Card
import com.prothoughts.app.ui.MainActivity
import com.prothoughts.app.ui.Page
import com.prothoughts.app.ui.Palette
import com.prothoughts.app.ui.ProgressLine
import com.prothoughts.app.ui.PtButton
import com.prothoughts.app.ui.ToggleView
import com.prothoughts.app.ui.Type
import com.prothoughts.app.ui.WRAP
import com.prothoughts.app.ui.caption
import com.prothoughts.app.ui.dp
import com.prothoughts.app.ui.hbox
import com.prothoughts.app.ui.line
import com.prothoughts.app.ui.lp
import com.prothoughts.app.ui.settingRow
import com.prothoughts.app.ui.text
import com.prothoughts.app.ui.vbox
import com.prothoughts.app.update.Updater
import java.util.Locale

class UpdatesPage(act: MainActivity) : Page(act) {
    override val navTitle = "Updates"

    private lateinit var status: TextView
    private lateinit var checkButton: PtButton
    private lateinit var installButton: PtButton
    private lateinit var bar: ProgressLine
    private lateinit var releaseBox: View
    private lateinit var releaseTitle: TextView
    private lateinit var releaseMeta: TextView
    private lateinit var releaseNotes: TextView

    private val listener: () -> Unit = { refresh() }

    override fun build(): View {
        val (root, col) = scaffold("Updates", "Pro Thoughts updates itself from its GitHub releases.")

        val card = Card(ctx)
        val head = ctx.hbox()
        val left = ctx.vbox()
        left.addView(ctx.caption("Installed"))
        left.addView(ctx.text(BuildConfig.VERSION_NAME, 30f, Palette.TEXT, Type.light).apply { fontFeatureSettings = "tnum" }, lp(t = 4.dp))
        head.addView(left, lp(0, WRAP, 1f))
        checkButton = PtButton(ctx, "Check for updates") { Updater.check() }
        head.addView(checkButton, lp(WRAP, WRAP))
        card.add(head)
        status = ctx.text("", 13f, Palette.TEXT_2)
        card.add(status, 10.dp)

        val rel = ctx.vbox()
        rel.addView(ctx.line())
        releaseTitle = ctx.text("", 16f, Palette.TEXT, Type.medium)
        rel.addView(releaseTitle, lp(t = 16.dp))
        releaseMeta = ctx.text("", 12.5f, Palette.TEXT_3)
        rel.addView(releaseMeta, lp(t = 4.dp))
        releaseNotes = ctx.text("", 13f, Palette.TEXT_2)
        rel.addView(releaseNotes, lp(t = 12.dp))
        installButton = PtButton(ctx, "Download and install", PtButton.Kind.PRIMARY) { Updater.downloadAndInstall(ctx) }
        rel.addView(installButton, lp(WRAP, WRAP, t = 16.dp))
        bar = ProgressLine(ctx)
        rel.addView(bar, lp(t = 14.dp))
        releaseBox = rel
        card.add(rel, 16.dp)
        col.section(card, 20.dp)

        val auto = ToggleView(ctx, Prefs.autoUpdateCheck).apply { onChange = { on -> Prefs.autoUpdateCheck = on } }
        val settings = Card(ctx, "Settings")
        settings.add(ctx.settingRow("Check automatically", "Looks for a new version when Pro Thoughts opens, at most every few hours.", auto, withLine = false), 4.dp)
        col.section(settings)

        col.section(
            ctx.text(
                "With the shell bridge connected, updates install without a prompt. Without it, the headset asks you to confirm " +
                    "the install. Your settings are kept.",
                12.5f, Palette.TEXT_3,
            ),
            20.dp,
        )
        return root
    }

    override fun onShow() {
        Updater.addListener(listener)
        refresh()
    }

    override fun onHide() {
        Updater.removeListener(listener)
    }

    private fun refresh() {
        val r = Updater.release
        status.setTextColor(Palette.TEXT_2)
        status.text = when (Updater.state) {
            Updater.State.IDLE -> if (Prefs.lastUpdateCheck > 0) "Not checked since opening." else "Not checked yet."
            Updater.State.CHECKING -> "Checking GitHub"
            Updater.State.UP_TO_DATE -> if (r == null) "No releases published yet." else "You have the latest version."
            Updater.State.AVAILABLE -> "Version ${r?.version} is available."
            Updater.State.DOWNLOADING -> String.format(Locale.US, "Downloading  %.0f%%", Updater.progress * 100)
            Updater.State.INSTALLING -> Updater.message ?: "Installing"
            Updater.State.FAILED -> Updater.message ?: "Something went wrong."
        }
        if (Updater.state == Updater.State.FAILED) status.setTextColor(Palette.BAD)
        if (Updater.state == Updater.State.AVAILABLE) status.setTextColor(Palette.ACCENT)

        checkButton.isEnabled = !Updater.busy
        val showRelease = r != null && Updater.isNewer(r.version, BuildConfig.VERSION_NAME)
        releaseBox.visibility = if (showRelease) View.VISIBLE else View.GONE
        if (r != null) {
            releaseTitle.text = r.title
            val size = if (r.sizeBytes > 0) String.format(Locale.US, "%.1f MB", r.sizeBytes / 1_048_576f) else ""
            releaseMeta.text = listOf("Version ${r.version}", r.published, size).filter { it.isNotEmpty() }.joinToString("  /  ")
            releaseNotes.text = r.notes.ifEmpty { "No release notes." }
        }
        installButton.isEnabled = !Updater.busy
        installButton.text = if (Bridge.isConnected) "Download and install" else "Download and install (asks to confirm)"
        bar.visibility = if (Updater.state == Updater.State.DOWNLOADING || Updater.state == Updater.State.INSTALLING) View.VISIBLE else View.GONE
        bar.progress = Updater.progress
    }
}
