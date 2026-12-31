package com.example.androidautodisplay

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.text.SpannableString
import android.text.Spanned
import android.text.style.RelativeSizeSpan
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.util.Date
import java.util.Locale

/** Dashboard geometry is independent of the AA session and owns no SurfaceView. */
internal class BvLauncherUi(
    private val activity: AppCompatActivity,
    private val root: FrameLayout,
    private val onExpand: () -> Unit,
    private val onCollapse: () -> Unit,
    private val onTechnical: () -> Unit,
    private val onExitTechnical: () -> Unit,
    private val onExport: () -> Unit,
    private val backups: BackupActions,
    private val onHome: () -> Unit,
    private val onGeometryChanged: () -> Unit,
    private val onPrevious: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onNext: () -> Unit
) {
    private enum class Page { HOME, SOUND, DATA, APPS, SETTINGS }
    private data class Palette(val bg: Int, val card: Int, val text: Int, val muted: Int,
        val accent: Int, val edge: Int, val highlight: Int)
    private val day = Palette(Color.rgb(18,21,22), Color.rgb(39,42,44), Color.rgb(244,246,246),
        Color.rgb(184,194,197), Color.rgb(52,61,64), Color.rgb(78,86,88), Color.rgb(129,138,140))
    private val nightBase = Palette(Color.rgb(8,11,12), Color.rgb(23,27,28), NightColorRamp.WHITE,
        Color.rgb(174,181,184), Color.rgb(34,40,42), Color.rgb(56,64,66), Color.rgb(89,100,104))
    // Open-font approximation of the period's neo-grotesque typography; not claimed OEM.
    private val regularFont by lazy { runCatching { Typeface.createFromAsset(activity.assets, "fonts/LiberationSans-Regular.ttf") }.getOrDefault(Typeface.SANS_SERIF) }
    private val boldFont by lazy { runCatching { Typeface.createFromAsset(activity.assets, "fonts/LiberationSans-Bold.ttf") }
        .getOrDefault(Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)) }
    private var palette = nightBase
    private var page = Page.HOME
    private var projection = false
    private var starting = false
    private var full = false
    private var technical = false
    private var lastPanelKey: String? = null
    private var lastChromeKey: String? = null
    private var dataStatus: TextView? = null
    private var geometryStatus: TextView? = null
    private var running = false
    private val ticker = Handler(Looper.getMainLooper())
    private val prefs = activity.getSharedPreferences(Constants.PROJECTION_PREFS, Context.MODE_PRIVATE)
    private val fuelLog = FuelLog(activity)
    private val demo: Boolean get() = prefs.getBoolean(Constants.BV_DEMO_VALUES, true)
    private val linkBands: Boolean get() = prefs.getBoolean(Constants.BV_LINK_BANDS, true)
    private val customNight: Boolean get() = prefs.getBoolean(Constants.BV_NIGHT_CUSTOM, false)
    private val nightPosition: Int get() = prefs.getInt(Constants.BV_NIGHT_COLOR_POSITION, NightColorRamp.DEFAULT_POSITION)
        .coerceIn(0, NightColorRamp.POSITION_MAX)
    private val nightIntensity: Int get() = prefs.getInt(Constants.BV_NIGHT_COLOR_INTENSITY, NightColorRamp.DEFAULT_INTENSITY)
        .coerceIn(NightColorRamp.MIN_INTENSITY, 100)
    private var demoDsp = prefs.getInt(Constants.BV_DEMO_DSP, 1).coerceIn(1, 3)
    private var measuredAverage = "—"
    private data class MetricBinding(val view: TextView, val sample: String, val unit: String, val average: Boolean)
    private val metricBindings = mutableListOf<MetricBinding>()
    private val dspProfiles = linkedMapOf<Button, Int>()
    val headerHeight = dp(58)

    private val chromeCards = mutableListOf<View>()
    private val chromeText = mutableListOf<Pair<TextView, Boolean>>()
    private val buttons = mutableListOf<Button>()
    private val tabs = linkedMapOf<Page, Button>()

    private val rail = column(Gravity.CENTER).apply { setPadding(dp(3), dp(4), dp(3), dp(4)) }
    private val fuel = column(Gravity.CENTER).apply { setPadding(0, 0, 0, 0) }
    private val footer = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val panel = FrameLayout(activity).apply { isClickable = true }
    private val scroll = ScrollView(activity).apply {
        isFillViewport = true
        overScrollMode = View.OVER_SCROLL_NEVER
    }
    private val panelContent = column(Gravity.CENTER).apply { setPadding(dp(12), dp(9), dp(12), dp(9)) }
    private val clock = chromeLabel("", 14f, true)
    private val expand = button("Ampliar\nAA") { select(Page.HOME); onExpand() }.apply {
        contentDescription = "Ampliar Android Auto a pantalla completa"
        textSize = 13f
    }
    private val collapse = button("BV · Inicio") { onCollapse() }
    private val technicalBack = button("Volver a BV") { onExitTechnical() }
    private val logo = button("BV") { select(Page.APPS) }.apply {
        textSize = 24f
        contentDescription = "Abrir aplicaciones"
    }
    private val reset = button("Cargar\ntanque") { showRefuelDialog() }.apply {
        contentDescription = "Registrar carga de combustible"
        textSize = 12f
    }
    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            refreshDynamic()
            ticker.postDelayed(this, 1000L)
        }
    }

    init {
        rail.addView(clock, weightedColumn(0.9f))
        listOf(Page.HOME to "Inicio", Page.SOUND to "Audio", Page.DATA to "Datos", Page.SETTINGS to "Ajustes").forEach { (target, label) ->
            val b = button(label) { select(target); if (target == Page.HOME) onHome() }
            tabs[target] = b
            rail.addView(b, weightedColumn(1f).apply { topMargin = dp(4) })
        }
        fuel.addView(metric("R. inst.", "15.8", "km/L"), weightedColumn(1f).apply { bottomMargin = dp(1) })
        fuel.addView(metric("R. prom.", "14.5", "km/L", average = true), weightedColumn(1f).apply { bottomMargin = dp(1) })
        fuel.addView(reset, weightedColumn(0.8f))

        // All displayed mock readings are visual samples; nothing is written to the fuel log.
        listOf(Triple("MOTOR", "89", "°C"), Triple("TRANS.", "74", "°C"),
            Triple("VOLT", "13.9", "V"), Triple("DTC", "0", ""), Triple("ACEITE", "96", "°C"))
            .forEach { (label, sample, unit) ->
                val indicator = metric(label, sample, unit, compact = true).apply {
                    isClickable = true
                    isFocusable = true
                    contentDescription = "$label. Abrir Diagnostics OBD-II"
                    setOnClickListener { openObd() }
                    val selectable = android.util.TypedValue()
                    if (activity.theme.resolveAttribute(android.R.attr.selectableItemBackground, selectable, true) &&
                        selectable.resourceId != 0) foreground = activity.getDrawable(selectable.resourceId)
                }
                footer.addView(indicator, weightedRow(1f).apply { marginEnd = dp(1) })
            }
        footer.addView(expand, weightedRow(1.15f).apply { marginEnd = dp(1) })
        val dspCard = column(Gravity.CENTER).apply { setPadding(dp(1), dp(1), dp(1), dp(1)) }
        chromeCards.add(dspCard)
        dspCard.addView(chromeLabel("DSP", 10f, false).apply { maxLines = 1 }, weightedColumn(0.65f))
        val dspButtons = LinearLayout(activity).apply { orientation = LinearLayout.HORIZONTAL }
        (1..3).forEach { index ->
            val b = button(index.toString()) { selectDemoDsp(index) }.apply {
                contentDescription = "Perfil DSP $index (demostración visual)"
            }
            dspProfiles[b] = index
            dspButtons.addView(b, weightedRow(1f).apply { marginStart = dp(1); marginEnd = dp(1) })
        }
        dspCard.addView(dspButtons, weightedColumn(1.35f))
        footer.addView(dspCard, weightedRow(2.2f))

        scroll.addView(panelContent, FrameLayout.LayoutParams(-1, -2))
        panel.addView(scroll, FrameLayout.LayoutParams(-1, -1))
        root.addView(panel, FrameLayout.LayoutParams(1, 1))
        root.addView(rail, FrameLayout.LayoutParams(1, 1))
        root.addView(fuel, FrameLayout.LayoutParams(1, 1))
        root.addView(footer, FrameLayout.LayoutParams(1, 1))
        root.addView(logo, FrameLayout.LayoutParams(1, 1))
        root.addView(collapse, FrameLayout.LayoutParams(dp(116), dp(48), Gravity.TOP or Gravity.END).apply {
            topMargin = dp(6); marginEnd = dp(6)
        })
        root.addView(technicalBack, FrameLayout.LayoutParams(dp(130), dp(46), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = dp(6)
        })
        refreshFuel()
        render(false, false, false, false)
    }

    fun geometry(): DashboardGeometry.Dashboard {
        val (screenW, screenH) = ProjectionResolutionOptions.screenSize(activity)
        val width = if (root.width >= 64) root.width else maxOf(screenW, screenH).coerceAtLeast(64)
        val height = if (root.height >= 64) root.height else minOf(screenW, screenH).coerceAtLeast(64)
        return DashboardGeometry.dashboard(width, height,
            prefs.getInt(Constants.BV_FUEL_BAND_PERCENT, DashboardGeometry.DEFAULT_BAND),
            prefs.getInt(Constants.BV_BOTTOM_BAND_PERCENT, DashboardGeometry.DEFAULT_BAND), linkBands)
    }

    private fun place(view: View, bounds: DashboardGeometry.Box) {
        val old = view.layoutParams as FrameLayout.LayoutParams
        if (old.width == bounds.width && old.height == bounds.height &&
            old.leftMargin == bounds.left && old.topMargin == bounds.top) return
        view.layoutParams = FrameLayout.LayoutParams(bounds.width, bounds.height, Gravity.TOP or Gravity.LEFT).apply {
            leftMargin = bounds.left
            topMargin = bounds.top
        }
    }

    fun reloadBackup() {
        demoDsp = prefs.getInt(Constants.BV_DEMO_DSP, 1).coerceIn(1, 3)
        lastPanelKey = null
        lastChromeKey = null
        refreshFuel()
    }

    fun start() {
        if (running) return
        running = true
        refreshDynamic()
        ticker.postDelayed(tick, 1000L)
    }

    fun stop() { running = false; ticker.removeCallbacks(tick) }

    fun render(hasProjection: Boolean, connecting: Boolean, fullscreen: Boolean, inTechnical: Boolean) {
        projection = hasProjection; starting = connecting
        full = hasProjection && fullscreen; technical = inTechnical
        val g = geometry()
        place(rail, g.rail); place(fuel, g.telemetry)
        place(footer, g.footer); place(logo, g.logo); place(panel, g.panel)
        renderCurrent()
    }

    fun showHome() { select(Page.HOME) }
    fun hasOpenPage(): Boolean = page != Page.HOME && !full && !technical
    fun goBack(): Boolean {
        if (page == Page.HOME || full || technical) return false
        select(Page.HOME); onHome(); return true
    }

    private fun select(nextPage: Page) {
        if (page != nextPage) { page = nextPage; lastPanelKey = null }
        renderCurrent()
    }

    private fun refreshDynamic() { renderCurrent() }

    private fun renderCurrent() {
        val nightMode = IlluminationManager.latestSnapshot.effectiveNight != false
        val nextPalette = if (nightMode) nightPalette(customNight, nightPosition, nightIntensity) else day
        val changed = palette != nextPalette
        palette = nextPalette
        if (changed) lastPanelKey = null
        val dashboard = !full && !technical
        listOf(fuel, footer, logo).forEach { it.visibility = if (dashboard) View.VISIBLE else View.GONE }
        val nativeMenu = dashboard && (!projection || page != Page.HOME)
        // The phone supplies all AA chrome on Home. The BV rail only appears in native pages.
        rail.visibility = if (nativeMenu) View.VISIBLE else View.GONE
        panel.visibility = if (nativeMenu) View.VISIBLE else View.GONE
        collapse.visibility = if (full && !technical) View.VISIBLE else View.GONE
        technicalBack.visibility = if (technical) View.VISIBLE else View.GONE
        expand.isEnabled = projection && !starting
        if (!technical) root.setBackgroundColor(palette.bg)
        panel.setBackgroundColor(palette.card)
        rail.setBackgroundColor(palette.bg)
        if (changed || lastChromeKey == null) {
            chromeCards.forEach { it.background = bevel(false) }
            chromeText.forEach { (view, strong) -> view.setTextColor(if (strong) palette.text else palette.muted) }
        }
        clock.text = DateFormat.getTimeFormat(activity).format(Date())
        val chromeKey = "${page.name}/$nightMode/${palette.text}/$projection/$starting/$demo/$demoDsp/$linkBands"
        if (chromeKey != lastChromeKey) {
            lastChromeKey = chromeKey
            logo.text = if (demo) "BV\nDEMO" else "BV"
            logo.contentDescription = if (demo) "BV. Datos ficticios de demostración. Abrir aplicaciones" else "Abrir aplicaciones"
            dspProfiles.keys.forEach { it.isEnabled = demo }
            buttons.forEach { styleButton(it, (it == logo && page == Page.APPS) || tabs[page] == it ||
                (demo && dspProfiles[it] == demoDsp)) }
            refreshMetrics()
        }

        val key = page.name + "/" + projection + "/" + starting + "/" + nightMode + "/" + palette.text + "/" + demo + "/" + linkBands
        if (panel.visibility == View.VISIBLE && key != lastPanelKey) { lastPanelKey = key; rebuildPanel() }
        updateData()
    }

    private fun rebuildPanel() {
        panelContent.removeAllViews()
        dataStatus = null
        geometryStatus = null
        panelContent.gravity = if (page == Page.HOME) Gravity.CENTER else Gravity.TOP
        when (page) {
            Page.HOME -> {
                addText("Android Auto", 26f, true)
                addText("Conecta tu teléfono", 15f)
                addAction("Conexión y configuración", true, onTechnical)
            }
            Page.SOUND -> {
                addText("Fuentes de sonido", 21f, true)
                if (projection && !starting) {
                    addAction("AA · Anterior") { onPrevious() }
                    addAction("AA · Reproducir / pausar") { onPlayPause() }
                    addAction("AA · Siguiente") { onNext() }
                }
                addAction("Radio FM") { openPackage("com.nwd.radio") }
                addAction("Música Bluetooth") { openPackage("com.nwd.bt.music") }
                addAction("Ecualizador / DSP") { openPackage("com.nwd.audioset") }
                addAction("Teléfono Bluetooth") { openPackage("com.nwd.android.phone") }
            }
            Page.DATA -> {
                addText("Datos del vehículo", 21f, true)
                dataStatus = addText("", 15f)
                addText(if (demo) "DEMO: los valores del tablero son ficticios, no lecturas del vehículo. DSP solo cambia de perfil visual." else "Telemetría OBD-II pendiente de validación.", 13f)
                addText("Promedio real registrado: $measuredAverage km/L", 13f, true)
                addAction("Abrir Diagnostics OBD-II") { openObd() }
                addText("Registro de combustible", 16f, true)
                addAction("Registrar carga") { showRefuelDialog() }
                addAction("Exportar historial (CSV)") { shareFuelHistory() }
                val entries = runCatching { fuelLog.entries() }.getOrNull()
                if (entries == null) addText("No se pudo leer el historial. No se sobrescribirá.", 13f)
                else if (entries.isEmpty()) addText("Sin cargas registradas", 13f)
                else {
                    addText("${entries.size} cargas · últimas cinco:", 13f)
                    entries.takeLast(5).reversed().forEach {
                        val date = DateFormat.getDateFormat(activity).format(Date(it.timeMs))
                        addText("$date · ${"%.2f".format(Locale.US, it.liters)} L · " +
                            "${"%.2f".format(Locale.US, it.costCents / 100.0)} MXN · ${it.odometerKm} km" +
                            (if (it.fullTank) " · lleno" else " · parcial"), 13f)
                    }
                }
                addText("El promedio real se calcula entre dos llenados completos. La demostración no altera el historial.", 12f)
            }
            Page.APPS -> {
                addText("Aplicaciones", 21f, true)
                val pm = activity.packageManager
                val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                val apps = runCatching { pm.queryIntentActivities(intent, 0) }.getOrDefault(emptyList())
                    .filter { it.activityInfo.packageName != activity.packageName }
                    .distinctBy { it.activityInfo.packageName }
                    .sortedBy { it.loadLabel(pm).toString().lowercase(Locale.ROOT) }
                if (apps.isEmpty()) addText("Sin aplicaciones disponibles", 14f)
                apps.forEach { info ->
                    addAction(info.loadLabel(pm).toString()) {
                        open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                            .setClassName(info.activityInfo.packageName, info.activityInfo.name))
                    }
                }
            }
            Page.SETTINGS -> {
                addText("Iluminación", 21f, true)
                val currentNight = if (customNight) NightColorRamp.hex(NightColorRamp.colorAt(nightPosition, nightIntensity)) else "Blanco"
                addAction("Color nocturno · $currentNight", true) { showNightColorDialog() }
                addText("De día siempre blanco. Solo cambia la interfaz BV, no Android Auto ni el MCU.", 12f)
                addText("Dimensiones del tablero", 21f, true)
                addAction(if (linkBands) "16:9 vinculado · separar franjas" else "Franjas independientes · vincular 16:9", true) {
                    val current = prefs.getInt(Constants.BV_FUEL_BAND_PERCENT, DashboardGeometry.DEFAULT_BAND)
                        .coerceIn(DashboardGeometry.MIN_BAND, DashboardGeometry.MAX_BAND)
                    prefs.edit().putBoolean(Constants.BV_LINK_BANDS, !linkBands)
                        .putInt(Constants.BV_FUEL_BAND_PERCENT, current)
                        .putInt(Constants.BV_BOTTOM_BAND_PERCENT, current).apply()
                    lastPanelKey = null
                    onGeometryChanged()
                    renderCurrent()
                }
                addBandSlider(if (linkBands) "Ambas franjas" else "Ancho combustible", Constants.BV_FUEL_BAND_PERCENT,
                    DashboardGeometry.DEFAULT_BAND, DashboardGeometry.MIN_BAND, DashboardGeometry.MAX_BAND)
                if (!linkBands) addBandSlider("Alto telemetría", Constants.BV_BOTTOM_BAND_PERCENT,
                    DashboardGeometry.DEFAULT_BAND, DashboardGeometry.MIN_BAND, DashboardGeometry.MAX_BAND)
                geometryStatus = addText("", 13f)
                addAction("Restablecer 12% y 16:9") {
                    prefs.edit().remove(Constants.BV_FUEL_BAND_PERCENT).remove(Constants.BV_BOTTOM_BAND_PERCENT)
                        .putBoolean(Constants.BV_LINK_BANDS, true).apply()
                    lastPanelKey = null
                    onGeometryChanged()
                    renderCurrent()
                }
                addAction(if (demo) "DEMO activo · ocultar datos ficticios" else "Activar demostración de valores y DSP") {
                    prefs.edit().putBoolean(Constants.BV_DEMO_VALUES, !demo).apply()
                    lastPanelKey = null
                    lastChromeKey = null
                    refreshMetrics()
                    renderCurrent()
                }
                addText("Tipografía: Liberation Sans, aproximación libre a la estética de la época.", 12f)
                addText("Respaldo de datos", 21f, true)
                addText("Guarda el archivo fuera de la aplicación. Contiene ajustes e historial sin cifrar.", 12f)
                addAction("Crear respaldo", action = backups::export)
                addAction("Validar y restaurar respaldo", action = backups::importFile)
                addAction("Exportar diagnóstico", false, onExport)
                addAction("Ajustes técnicos de LibAuto", false, onTechnical)
                addAction("Launcher original") {
                    val pkg = "com.android.launchertheme"
                    open(activity.packageManager.getLaunchIntentForPackage(pkg)
                        ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).setPackage(pkg))
                }
            }
        }
        scroll.scrollTo(0, 0)
    }

    /** Night palette is entirely local to BV; selected color does not change the AA stream. */
    private fun nightPalette(custom: Boolean, position: Int, intensity: Int): Palette {
        if (!custom) return nightBase
        val fg = NightColorRamp.colorAt(position, intensity)
        fun tint(base: Int, fraction: Double) = NightColorRamp.mix(base, fg, fraction)
        return nightBase.copy(text = fg,
            muted = NightColorRamp.mix(nightBase.bg, fg, 0.82),
            accent = tint(nightBase.accent, 0.08),
            edge = tint(nightBase.edge, 0.12),
            highlight = tint(nightBase.highlight, 0.15))
    }

    private fun showNightColorDialog() {
        var custom = customNight
        var position = nightPosition
        var intensity = nightIntensity
        val neutral = nightBase
        val content = column(Gravity.TOP).apply {
            setPadding(dp(16), dp(2), dp(16), dp(8))
            setBackgroundColor(neutral.card)
        }
        fun label(message: String, size: Float = 13f, bold: Boolean = false) = text(message, size, bold).apply {
            setTextColor(neutral.text)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            maxLines = 2
        }
        val mode = RadioGroup(activity).apply { orientation = RadioGroup.HORIZONTAL }
        val whiteMode = RadioButton(activity).apply {
            id = View.generateViewId(); text = "Blanco"; typeface = regularFont
            setTextColor(neutral.text); buttonTintList = ColorStateList.valueOf(neutral.text)
        }
        val customMode = RadioButton(activity).apply {
            id = View.generateViewId(); text = "Personalizado"; typeface = regularFont
            setTextColor(neutral.text); buttonTintList = ColorStateList.valueOf(neutral.text)
        }
        mode.addView(whiteMode, RadioGroup.LayoutParams(0, -2, 1f))
        mode.addView(customMode, RadioGroup.LayoutParams(0, -2, 1.3f))
        mode.check(if (custom) customMode.id else whiteMode.id)
        content.addView(mode, LinearLayout.LayoutParams(-1, -2))

        val preview = text("MOTOR  89°C     ·     VOLT  13.9 V", 18f, true)
        content.addView(preview, LinearLayout.LayoutParams(-1, dp(50)).apply { topMargin = dp(4) })
        val hex = label("", 13f, true)
        content.addView(hex, LinearLayout.LayoutParams(-1, dp(24)))
        val customArea = column(Gravity.TOP)
        val toneLabel = label("Amarillo pálido  ←→  Verde limón")
        customArea.addView(toneLabel)
        val toneThumb = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setSize(dp(20), dp(20))
            setColor(NightColorRamp.colorAt(position, intensity))
            setStroke(dp(2).coerceAtLeast(1), NightColorRamp.WHITE)
        }
        val tone = SeekBar(activity).apply {
            max = NightColorRamp.POSITION_MAX
            progress = position
            contentDescription = "Tono nocturno, de amarillo pálido a verde limón"
            progressTintList = null
            progressBackgroundTintList = null
            progressDrawable = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, NightColorRamp.stops()).apply {
                cornerRadius = dp(8).toFloat()
                setSize(dp(240), dp(14))
            }
            thumbTintList = null
            thumb = toneThumb
            splitTrack = false
            setPadding(dp(14), 0, dp(14), 0)
        }
        customArea.addView(tone, LinearLayout.LayoutParams(-1, dp(34)))
        val intensityLabel = label("")
        customArea.addView(intensityLabel)
        val strength = SeekBar(activity).apply {
            max = 100 - NightColorRamp.MIN_INTENSITY
            progress = intensity - NightColorRamp.MIN_INTENSITY
            contentDescription = "Intensidad del tono nocturno"
        }
        customArea.addView(strength, LinearLayout.LayoutParams(-1, dp(34)))
        content.addView(customArea, LinearLayout.LayoutParams(-1, -2))

        fun updatePreview() {
            val sample = nightPalette(custom, position, intensity)
            preview.setTextColor(sample.text)
            preview.background = BvBevelDrawable(sample.card, sample.edge, sample.highlight,
                dp(7).toFloat().coerceAtLeast(2f), dp(1).toFloat().coerceAtLeast(1f))
            hex.text = "Vista previa · ${NightColorRamp.hex(sample.text)}"
            intensityLabel.text = "Intensidad: $intensity%"
            customArea.visibility = if (custom) View.VISIBLE else View.GONE
            toneThumb.setColor(NightColorRamp.colorAt(position, intensity))
            strength.progressTintList = ColorStateList.valueOf(sample.text)
            strength.thumbTintList = ColorStateList.valueOf(sample.text)
        }
        mode.setOnCheckedChangeListener { _, checkedId ->
            custom = checkedId == customMode.id
            updatePreview()
        }
        fun listen(bar: SeekBar, onProgress: (Int) -> Unit) {
            bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (fromUser) { onProgress(progress); updatePreview() }
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        listen(tone) { position = it }
        listen(strength) { intensity = it + NightColorRamp.MIN_INTENSITY }
        updatePreview()

        val form = ScrollView(activity).apply {
            addView(content)
            setBackgroundColor(neutral.card)
        }
        val title = label("Color de iluminación nocturna", 19f, true).apply {
            setPadding(dp(16), dp(10), dp(16), dp(4))
            setBackgroundColor(neutral.card)
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(activity)
            .setCustomTitle(title)
            .setView(form)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar") { _, _ ->
                prefs.edit().putBoolean(Constants.BV_NIGHT_CUSTOM, custom)
                    .putInt(Constants.BV_NIGHT_COLOR_POSITION, position)
                    .putInt(Constants.BV_NIGHT_COLOR_INTENSITY, intensity).apply()
                lastPanelKey = null
                lastChromeKey = null
                // Appearance only: no connection refresh, geometry change or AA restart.
                renderCurrent()
            }
            .create()
        dialog.setOnShowListener {
            dialog.window?.setBackgroundDrawable(ColorDrawable(neutral.card))
            listOf(android.app.AlertDialog.BUTTON_NEGATIVE, android.app.AlertDialog.BUTTON_POSITIVE).forEach {
                dialog.getButton(it).apply { setTextColor(neutral.text); typeface = boldFont }
            }
        }
        dialog.show()
    }

    private fun addBandSlider(label: String, key: String, default: Int, minimum: Int, maximum: Int) {
        val current = prefs.getInt(key, default).coerceIn(minimum, maximum)
        val value = addText("$label: $current%", 14f, true)
        val bar = SeekBar(activity).apply {
            this.max = maximum - minimum
            progress = current - minimum
            contentDescription = label
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                    if (!fromUser) return
                    val percent = minimum + progress
                    value.text = "$label: $percent%"
                    val edit = prefs.edit().putInt(key, percent)
                    if (linkBands) edit.putInt(Constants.BV_BOTTOM_BAND_PERCENT, percent)
                    edit.apply()
                    onGeometryChanged()
                }
                override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                override fun onStopTrackingTouch(seekBar: SeekBar?) {}
            })
        }
        panelContent.addView(bar, LinearLayout.LayoutParams(-1, dp(44)))
    }

    private fun updateData() {
        geometryStatus?.let {
            val g = geometry()
            it.text = "Área AA: ${g.map.width} × ${g.map.height} px" +
                (if (linkBands) " · 16:9" else "") + ". Reconecta AA si cambias el formato negociado."
        }
        val snapshot = IlluminationManager.latestSnapshot
        val light = when (snapshot.detectedNight) {
            true -> "Encendidas · Noche"; false -> "Apagadas · Día"; null -> "Sin lectura válida"
        }
        dataStatus?.text = "Iluminación: $light" +
            "\nRetroiluminación MCU: " + (snapshot.current?.toString() ?: "—") +
            "\nReferencia nocturna: " + (snapshot.nightReference?.toString() ?: "—") +
            "\nAndroid Auto: " + (if (starting) "Conectando" else if (projection) "Activo" else "Desconectado")
    }

    private fun refreshFuel() {
        val average = runCatching { FuelStatistics.lastCompleteAverage(fuelLog.entries()) }.getOrNull()
        measuredAverage = average?.let { "%.1f".format(Locale.US, it) } ?: "—"
        refreshMetrics()
    }

    private fun refreshMetrics() {
        for (metric in metricBindings) {
            val value = if (demo) metric.sample else if (metric.average) measuredAverage else "—"
            val display = if (metric.unit.isEmpty()) value else "$value ${metric.unit}"
            val formatted = SpannableString(display)
            if (metric.unit.isNotEmpty()) formatted.setSpan(RelativeSizeSpan(0.64f), value.length + 1,
                display.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            metric.view.text = formatted
        }
    }

    private fun selectDemoDsp(index: Int) {
        if (!demo) return
        demoDsp = index
        prefs.edit().putInt(Constants.BV_DEMO_DSP, index).apply()
        lastChromeKey = null
        renderCurrent()
        Toast.makeText(activity, "Perfil DSP $index (solo demostración; no cambia el sonido)", Toast.LENGTH_SHORT).show()
    }

    private fun showRefuelDialog() {
        val existing = runCatching { fuelLog.entries() }.getOrElse {
            Toast.makeText(activity, "No se pudo leer el historial; no se modificará.", Toast.LENGTH_LONG).show()
            return
        }
        val content = column(Gravity.TOP).apply { setPadding(dp(20), dp(5), dp(20), dp(8)); setBackgroundColor(palette.card) }
        fun field(label: String, hintText: String, decimal: Boolean): EditText {
            content.addView(TextView(activity).apply {
                text = label; textSize = 14f; typeface = regularFont; setTextColor(palette.muted)
            })
            return EditText(activity).apply {
                hint = hintText
                setSingleLine(true)
                inputType = InputType.TYPE_CLASS_NUMBER or (if (decimal) InputType.TYPE_NUMBER_FLAG_DECIMAL else 0)
                textSize = 21f
                typeface = boldFont
                setTextColor(palette.text)
                setHintTextColor(palette.muted)
                backgroundTintList = ColorStateList.valueOf(palette.edge)
                content.addView(this, LinearLayout.LayoutParams(-1, -2))
            }
        }
        val liters = field("Litros cargados", "0.00 L", true)
        val amount = field("Importe pagado (MXN)", "0.00", true)
        val km = field("Kilometraje total del auto", existing.lastOrNull()?.let { "Último: ${it.odometerKm} km" } ?: "km", false)
        val full = CheckBox(activity).apply {
            text = "Tanque lleno"; isChecked = true; typeface = regularFont; setTextColor(palette.text)
            buttonTintList = ColorStateList.valueOf(palette.text)
        }
        content.addView(full)
        val form = ScrollView(activity).apply { addView(content) }
        val title = text("Registrar carga de combustible", 21f, true).apply {
            setTextColor(palette.text)
            setBackgroundColor(palette.card)
            gravity = Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(8))
        }
        val dialog = androidx.appcompat.app.AlertDialog.Builder(activity)
            .setCustomTitle(title)
            .setView(form)
            .setNegativeButton("Cancelar", null)
            .setPositiveButton("Guardar", null)
            .create()
        dialog.setOnShowListener {
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            dialog.window?.setBackgroundDrawable(bevel(false))
            listOf(android.app.AlertDialog.BUTTON_POSITIVE, android.app.AlertDialog.BUTTON_NEGATIVE).forEach {
                dialog.getButton(it).apply { setTextColor(palette.text); typeface = boldFont }
            }
            dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                try {
                    val entry = FuelStatistics.parse(liters.text.toString(), amount.text.toString(), km.text.toString(),
                        full.isChecked, System.currentTimeMillis())
                    fuelLog.add(entry)
                    refreshFuel()
                    lastPanelKey = null
                    renderCurrent()
                    Toast.makeText(activity, "Carga registrada", Toast.LENGTH_SHORT).show()
                    dialog.dismiss()
                } catch (error: Exception) {
                    Toast.makeText(activity, error.message ?: "No se pudo guardar.", Toast.LENGTH_LONG).show()
                }
            }
        }
        dialog.show()
    }

    private fun shareFuelHistory() {
        runCatching {
            val csv = fuelLog.csv()
            activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                type = "text/csv"
                putExtra(Intent.EXTRA_TEXT, csv)
            }, "Exportar cargas de combustible"))
        }.onFailure { Toast.makeText(activity, "No se pudo exportar el historial", Toast.LENGTH_SHORT).show() }
    }

    private fun openObd() = openPackage("com.bv.headunit.diagnostics")

    /** No tall spacers: label on one line, value and its smaller unit on one line. */
    private fun metric(label: String, sample: String, unit: String, compact: Boolean = false,
                       average: Boolean = false): LinearLayout {
        return column(Gravity.CENTER).apply {
            chromeCards.add(this)
            setPadding(dp(1), dp(1), dp(1), dp(1))
            val title = chromeLabel(label, if (compact) 11f else 13f, false).apply { maxLines = 1 }
            val value = chromeLabel("—", if (compact) 25f else 29f, true).apply { maxLines = 1 }
            metricBindings.add(MetricBinding(value, sample, unit, average))
            addView(title, weightedColumn(0.7f))
            addView(value, weightedColumn(1.3f))
        }
    }

    private fun openPackage(pkg: String) {
        val target = activity.packageManager.getLaunchIntentForPackage(pkg)
        if (target == null) Toast.makeText(activity, "Aplicación no disponible", Toast.LENGTH_SHORT).show()
        else open(target)
    }

    private fun open(intent: Intent) {
        runCatching { activity.startActivity(intent) }
            .onFailure { Toast.makeText(activity, "No se pudo abrir la aplicación", Toast.LENGTH_SHORT).show() }
    }

    private fun addText(message: String, size: Float, bold: Boolean = false): TextView {
        val label = text(message, size, bold).apply {
            setTextColor(if (bold) palette.text else palette.muted)
            maxLines = Int.MAX_VALUE
            gravity = if (page == Page.HOME) Gravity.CENTER else Gravity.START or Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }
        panelContent.addView(label, LinearLayout.LayoutParams(-1, -2))
        return label
    }

    private fun addAction(label: String, selected: Boolean = false, action: () -> Unit) {
        val b = button(label, false, action)
        styleButton(b, selected)
        panelContent.addView(b, LinearLayout.LayoutParams(-1, dp(45)).apply { topMargin = dp(4) })
    }

    private fun column(g: Int) = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; gravity = g }
    private fun weightedColumn(weight: Float) = LinearLayout.LayoutParams(-1, 0, weight)
    private fun weightedRow(weight: Float) = LinearLayout.LayoutParams(0, -1, weight)
    private fun text(value: String, size: Float, bold: Boolean = false) = TextView(activity).apply {
        this.text = value; textSize = size; gravity = Gravity.CENTER
        includeFontPadding = false
        typeface = if (bold) boldFont else regularFont
        maxLines = 2
    }
    private fun chromeLabel(value: String, size: Float, bold: Boolean): TextView =
        text(value, size, bold).apply {
            setAutoSizeTextTypeUniformWithConfiguration(8, size.toInt().coerceAtLeast(9), 1,
                android.util.TypedValue.COMPLEX_UNIT_SP)
        }.also { chromeText.add(it to bold) }
    private fun button(label: String, action: () -> Unit): Button = button(label, true, action)
    private fun button(label: String, register: Boolean, action: () -> Unit): Button =
        Button(activity).apply {
            text = label; isAllCaps = false; textSize = 12f
            typeface = boldFont; includeFontPadding = false; maxLines = 2
            minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
            setPadding(dp(1), 0, dp(1), 0)
            setAutoSizeTextTypeUniformWithConfiguration(8, 20, 1, android.util.TypedValue.COMPLEX_UNIT_SP)
            setOnClickListener { action() }
        }.also { if (register) buttons.add(it) }
    private fun bevel(selected: Boolean): Drawable = BvBevelDrawable(
        if (selected) palette.accent else palette.card,
        if (selected) palette.text else palette.edge, palette.highlight,
        dp(7).toFloat().coerceAtLeast(2f), dp(1).toFloat().coerceAtLeast(1f))
    private fun styleButton(button: Button, selected: Boolean) {
        button.backgroundTintList = null
        button.background = bevel(selected)
        button.setTextColor(if (button.isEnabled) palette.text else palette.muted)
        button.alpha = if (button.isEnabled) 1f else 0.62f
    }
    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density + 0.5f).toInt()
}
