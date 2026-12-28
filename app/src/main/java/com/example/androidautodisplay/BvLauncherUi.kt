package com.example.androidautodisplay

import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.Date
import java.util.Locale

/**
 * BV's native dashboard. All views sit in the existing projection Activity.
 * No decoder, SurfaceView, USB session or Android Auto protocol state is owned here.
 */
internal class BvLauncherUi(
    private val activity: AppCompatActivity,
    private val root: FrameLayout,
    private val onExpand: () -> Unit,
    private val onCollapse: () -> Unit,
    private val onTechnical: () -> Unit,
    private val onExitTechnical: () -> Unit,
    private val onExport: () -> Unit,
    private val onHome: () -> Unit
) {
    private enum class Page(val title: String) {
        HOME("Inicio"), SOUND("Sonido"), DATA("Auto Data"), APPS("Apps"), SETTINGS("Ajustes")
    }
    private data class Palette(val bg: Int, val card: Int, val text: Int, val muted: Int, val accent: Int, val onAccent: Int)
    private val day = Palette(Color.rgb(237,241,246), Color.WHITE, Color.rgb(22,33,46),
        Color.rgb(74,85,104), Color.rgb(23,84,133), Color.WHITE)
    private val night = Palette(Color.rgb(15,20,27), Color.rgb(29,38,49), Color.rgb(232,240,248),
        Color.rgb(162,181,197), Color.rgb(125,191,233), Color.rgb(12,30,44))
    private var palette = night
    private var page = Page.HOME
    private var projection = false
    private var starting = false
    private var full = false
    private var technical = false
    private var lastPanelKey: String? = null
    private var lastChromeKey: String? = null
    private var dataStatus: TextView? = null
    private var running = false
    private val ticker = Handler(Looper.getMainLooper())

    val headerHeight = dp(58)
    val footerHeight = dp(68)

    private val header = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), dp(4), dp(12), dp(4))
    }
    private val footer = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), dp(6), dp(10), dp(6))
    }
    private val panel = FrameLayout(activity).apply { isClickable = true }
    private val scroll = ScrollView(activity).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
    }
    private val panelContent = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(22), dp(16), dp(22), dp(16))
    }
    private val home = button("BV · Inicio") { select(Page.HOME); onHome() }
    private val connection = text("", 17f, bold = true)
    private val clock = text("", 17f, bold = true)
    private val expand = button("Expandir") { select(Page.HOME); onExpand() }
    private val collapse = button("BV · Inicio") { onCollapse() }.apply {
        contentDescription = "Volver a BV Launcher"
    }
    private val technicalBack = button("Volver a BV") { onExitTechnical() }
    private val tabs = linkedMapOf<Page, Button>()
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            refreshDynamic()
            ticker.postDelayed(this, 1000L)
        }
    }

    init {
        header.addView(home, LinearLayout.LayoutParams(dp(120), ViewGroup.LayoutParams.MATCH_PARENT))
        header.addView(connection, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
            marginStart = dp(12)
        })
        header.addView(clock, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            marginEnd = dp(12)
        })
        header.addView(expand, LinearLayout.LayoutParams(dp(104), ViewGroup.LayoutParams.MATCH_PARENT))
        listOf(Page.SOUND, Page.DATA, Page.APPS, Page.SETTINGS).forEach { tab ->
            val b = button(tab.title) { select(tab) }
            tabs[tab] = b
            footer.addView(b, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = dp(4)
                marginEnd = dp(4)
            })
        }
        scroll.addView(panelContent, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(scroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        root.addView(panel, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT).apply {
            topMargin = headerHeight
            bottomMargin = footerHeight
        })
        root.addView(header, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, headerHeight, Gravity.TOP))
        root.addView(footer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, footerHeight, Gravity.BOTTOM))
        root.addView(collapse, FrameLayout.LayoutParams(dp(116), dp(48), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(8)
            marginEnd = dp(8)
        })
        root.addView(technicalBack, FrameLayout.LayoutParams(dp(130), dp(46), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(8)
        })
        render(false, false, false, false)
    }

    fun start() {
        if (running) return
        running = true
        refreshDynamic()
        ticker.postDelayed(tick, 1000L)
    }

    fun stop() {
        running = false
        ticker.removeCallbacks(tick)
    }

    fun render(hasProjection: Boolean, connecting: Boolean, fullscreen: Boolean, inTechnical: Boolean) {
        projection = hasProjection
        starting = connecting
        full = hasProjection && fullscreen
        technical = inTechnical
        renderCurrent()
    }

    fun showHome() {
        select(Page.HOME)
    }

    fun hasOpenPage(): Boolean = page != Page.HOME && !full && !technical

    fun goBack(): Boolean {
        if (page == Page.HOME || full || technical) return false
        select(Page.HOME)
        onHome()
        return true
    }

    private fun select(next: Page) {
        if (page != next) {
            page = next
            lastPanelKey = null
        }
        renderCurrent()
    }

    private fun refreshDynamic() {
        val nextPalette = if (IlluminationManager.latestSnapshot.effectiveNight == false) day else night
        if (palette != nextPalette) {
            palette = nextPalette
            lastPanelKey = null
        }
        renderCurrent()
    }

    private fun renderCurrent() {
        val nextPalette = if (IlluminationManager.latestSnapshot.effectiveNight == false) day else night
        val changedTheme = palette != nextPalette
        palette = nextPalette
        if (changedTheme) lastPanelKey = null

        header.visibility = if (!full && !technical) View.VISIBLE else View.GONE
        footer.visibility = header.visibility
        collapse.visibility = if (full && !technical) View.VISIBLE else View.GONE
        technicalBack.visibility = if (technical) View.VISIBLE else View.GONE
        expand.visibility = if (projection && !full && !technical) View.VISIBLE else View.GONE
        panel.visibility = if (!full && !technical && (!projection || page != Page.HOME)) View.VISIBLE else View.GONE

        if (!technical) root.setBackgroundColor(palette.bg)
        header.setBackgroundColor(palette.bg)
        footer.setBackgroundColor(palette.bg)
        panel.setBackgroundColor(palette.bg)
        connection.setTextColor(palette.text)
        connection.text = when {
            starting -> "Conectando Android Auto"
            projection -> "Android Auto"
            else -> "Sin teléfono conectado"
        }
        clock.setTextColor(palette.text)
        clock.text = DateFormat.getTimeFormat(activity).format(Date())
        val chromeKey = page.name + "/" + (palette == night)
        if (chromeKey != lastChromeKey) {
            lastChromeKey = chromeKey
            styleButton(home, page == Page.HOME)
            styleButton(expand, true)
            styleButton(collapse, true)
            styleButton(technicalBack, true)
            tabs.forEach { (tab, button) -> styleButton(button, page == tab) }
        }

        // Rebuild only if the actual displayed page or its state changes.
        val key = page.name + "/" + projection + "/" + starting + "/" + (palette == night)
        if (panel.visibility == View.VISIBLE && key != lastPanelKey) {
            lastPanelKey = key
            rebuildPanel()
        }
        updateData()
    }

    private fun rebuildPanel() {
        panelContent.removeAllViews()
        dataStatus = null
        panelContent.gravity = if (page == Page.HOME) Gravity.CENTER else Gravity.TOP
        when (page) {
            Page.HOME -> {
                addText("Android Auto", 31f, bold = true)
                addText("Conecta tu teléfono por USB o inicia una conexión inalámbrica.", 17f)
                addAction("Conexión y configuración", true, onTechnical)
            }
            Page.SOUND -> {
                addText("Fuentes de sonido", 25f, bold = true)
                addAction("Radio FM") { openPackage("com.nwd.radio") }
                addAction("Música Bluetooth") { openPackage("com.nwd.bt.music") }
                addAction("Ecualizador / DSP") { openPackage("com.nwd.audioset") }
                addAction("Teléfono Bluetooth") { openPackage("com.nwd.android.phone") }
            }
            Page.DATA -> {
                addText("Datos del vehículo", 25f, bold = true)
                dataStatus = addText("", 19f)
                addText("Los datos de motor y OBD-II aún no están integrados.", 15f)
            }
            Page.APPS -> {
                addText("Aplicaciones", 25f, bold = true)
                val pm = activity.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val installed = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
                    .filter { it.activityInfo.packageName != activity.packageName }
                    .distinctBy { it.activityInfo.packageName }
                    .sortedBy { it.loadLabel(pm).toString().lowercase(Locale.ROOT) }
                if (installed.isEmpty()) addText("No se encontraron aplicaciones compatibles.", 17f)
                installed.forEach { info ->
                    addAction(info.loadLabel(pm).toString()) {
                        open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setClassName(info.activityInfo.packageName, info.activityInfo.name))
                    }
                }
            }
            Page.SETTINGS -> {
                addText("Ajustes", 25f, bold = true)
                addText("Tema automático según el MCU", 17f)
                addAction("Exportar diagnóstico", false, onExport)
                addAction("Ajustes técnicos de LibAuto", false, onTechnical)
                addAction("Launcher original") {
                    val original = "com.android.launchertheme"
                    val target = activity.packageManager.getLaunchIntentForPackage(original)
                        ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(original)
                    open(target)
                }
            }
        }
        scroll.scrollTo(0, 0)
    }

    private fun updateData() {
        val snapshot = IlluminationManager.latestSnapshot
        val light = when (snapshot.detectedNight) {
            true -> "Encendidas · Noche"
            false -> "Apagadas · Día"
            null -> "Sin lectura válida"
        }
        dataStatus?.text = "Iluminación: " + light +
            "\nRetroiluminación MCU: " + (snapshot.current?.toString() ?: "—") +
            "\nReferencia nocturna: " + (snapshot.nightReference?.toString() ?: "—") +
            "\nAndroid Auto: " + (if (starting) "Conectando" else if (projection) "Activo" else "Desconectado")
    }

    private fun openPackage(pkg: String) {
        val target = activity.packageManager.getLaunchIntentForPackage(pkg)
        if (target == null) {
            Toast.makeText(activity, "Aplicación no disponible", Toast.LENGTH_SHORT).show()
            return
        }
        open(target)
    }

    private fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }
            .onFailure { Toast.makeText(activity, "No se pudo abrir la aplicación", Toast.LENGTH_SHORT).show() }
    }

    private fun addText(message: String, size: Float, bold: Boolean = false): TextView {
        val label = text(message, size, bold).apply {
            setTextColor(if (bold) palette.text else palette.muted)
            gravity = if (page == Page.HOME) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, dp(5), 0, dp(5))
        }
        panelContent.addView(label, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT))
        return label
    }

    private fun addAction(label: String, selected: Boolean = false, action: () -> Unit) {
        val b = button(label, action)
        styleButton(b, selected)
        panelContent.addView(b, LinearLayout.LayoutParams(
            if (page == Page.HOME) ViewGroup.LayoutParams.WRAP_CONTENT else ViewGroup.LayoutParams.MATCH_PARENT,
            dp(54)
        ).apply { topMargin = dp(8) })
    }

    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(activity).apply {
        this.text = value
        textSize = size
        gravity = Gravity.CENTER_VERTICAL
        if (bold) setTypeface(typeface, Typeface.BOLD)
    }

    private fun button(label: String, action: () -> Unit) = Button(activity).apply {
        text = label
        isAllCaps = false
        textSize = 16f
        minWidth = 0
        minimumWidth = 0
        minHeight = 0
        minimumHeight = 0
        setPadding(dp(8), 0, dp(8), 0)
        setOnClickListener { action() }
    }

    private fun styleButton(button: Button, selected: Boolean) {
        button.backgroundTintList = null
        button.background = GradientDrawable().apply {
            setColor(if (selected) palette.accent else palette.card)
            cornerRadius = dp(10).toFloat()
        }
        button.setTextColor(if (selected) palette.onAccent else palette.text)
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + 0.5f).toInt()
}
