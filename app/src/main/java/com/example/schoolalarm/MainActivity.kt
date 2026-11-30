package com.example.schoolalarm

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import org.json.JSONObject
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var p: Prefs
    private val ui by lazy { Ui(this) }

    private lateinit var content: LinearLayout
    private lateinit var title: TextView
    private lateinit var subtitle: TextView
    private lateinit var navBar: LinearLayout

    private var tab = 0
    private var selDay = 1
    private var selWeek = 'A'
    private var scooter = false

    // Champs de l'onglet Réglages (null quand l'onglet n'est pas affiché)
    private var fSpeed: EditText? = null
    private var fTraffic: EditText? = null
    private var fBuffer: EditText? = null
    private var fRadius: EditText? = null
    private var fQuietStart: EditText? = null
    private var fQuietEnd: EditText? = null

    private val repo = "liylounash-afk/SchoolAlarm"
    private val days = listOf("Lun", "Mar", "Mer", "Jeu", "Ven")
    private val tabs = listOf("🏠" to "Accueil", "🗓" to "Cours", "📚" to "Devoirs", "📝" to "Notes", "⚙" to "Réglages")
    private val tabTitles = listOf("Accueil", "Emploi du temps", "Devoirs", "Notes", "Réglages")
    private val clockFmt = DateTimeFormatter.ofPattern("HH:mm")
    private val longDay = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)
    private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.FRENCH)
    private val weekDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.FRENCH)

    private fun dp(v: Int) = ui.dp(v)
    private fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
    private fun clock(millis: Long): String = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(clockFmt)
    private fun toast(m: String, long: Boolean = false) =
        Toast.makeText(this, m, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        p = Prefs(this)
        Notifier.ensureChannels(this)
        scooter = p.mode == "scooter"
        window.statusBarColor = ui.green

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ui.bg)
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(ui.green)
            setPadding(dp(18), dp(14), dp(18), dp(14))
        }
        title = ui.text("", 22f, Color.WHITE, true)
        subtitle = ui.text("", 13f, 0xCCFFFFFF.toInt())
        header.addView(title)
        header.addView(subtitle)
        root.addView(header)

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(2), dp(14), dp(24))
        }
        root.addView(ScrollView(this).apply { addView(content) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        navBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.WHITE)
            elevation = dp(8).toFloat()
        }
        root.addView(navBar)
        setContentView(root)

        initSelection()
        tab = if (needsSetup()) 4 else 0
        render()
        askBasicPermissions()
        Planner.schedule(this)
    }

    private fun needsSetup() = p.schoolLat.isNaN() || p.homeLat.isNaN()

    private fun showTab(i: Int) {
        if (tab == 4) savePrefs()
        tab = i
        render()
    }

    private fun render() {
        content.removeAllViews()
        fSpeed = null; fTraffic = null; fBuffer = null; fRadius = null; fQuietStart = null; fQuietEnd = null
        when (tab) {
            0 -> homeTab()
            1 -> coursesTab()
            2 -> homeworkTab()
            3 -> gradesTab()
            else -> settingsTab()
        }
        title.text = tabTitles[tab]
        subtitle.text = if (p.schoolLat.isNaN()) "Choisis ton école dans Réglages" else p.schoolAddress
        renderNav()
    }

    private fun renderNav() {
        navBar.removeAllViews()
        tabs.forEachIndexed { i, (icon, label) ->
            val sel = i == tab
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(0, dp(8), 0, dp(8))
                setOnClickListener { showTab(i) }
            }
            item.addView(ui.text(icon, 20f).apply { gravity = Gravity.CENTER })
            item.addView(ui.text(label, 11f, if (sel) ui.greenDark else ui.muted, sel).apply { gravity = Gravity.CENTER })
            navBar.addView(item, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    // ================= ACCUEIL =================

    private fun homeTab() {
        if (needsSetup()) {
            val c = ui.card(content)
            c.addView(ui.text("Bienvenue 👋", 18f, ui.ink, true))
            c.addView(ui.text("Choisis ton école et enregistre ta maison pour que les alarmes se calculent toutes seules.", 14f, ui.muted).apply { setPadding(0, dp(4), 0, dp(10)) })
            c.addView(ui.button("Ouvrir les réglages", true) { showTab(4) })
        }
        nextAlarmsCard()
        pauseCard()
        alarmsCard()
        pronoteStatusCard()
    }

    private fun nextAlarmsCard() {
        val hero = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF12A27F.toInt(), 0xFF0C7A5F.toInt())).apply {
            cornerRadius = dp(22).toFloat()
        }
        val box = ui.card(content, hero)
        box.setPadding(dp(20), dp(18), dp(20), dp(20))
        val now = System.currentTimeMillis()
        box.addView(ui.text("PROCHAINES ALARMES", 12f, 0xB3FFFFFF.toInt(), true))

        if (p.lastResult.isNotEmpty()) {
            box.addView(ui.text(p.lastResult, 18f, Color.WHITE, true).apply { setPadding(0, dp(8), 0, 0) })
            return
        }
        if (p.leaveAtMillis <= 0L && p.lunchAtMillis <= 0L) {
            box.addView(ui.text("Tes alarmes apparaîtront ici dès que l'école et la maison sont enregistrées.", 16f, Color.WHITE, true).apply { setPadding(0, dp(8), 0, 0) })
            return
        }
        if (p.leaveAtMillis > now) {
            box.addView(ui.text("${p.planDay} · premier cours ${p.planFirst}", 20f, Color.WHITE, true).apply { setPadding(0, dp(6), 0, 0) })
            box.addView(ui.text(p.planTrip, 13f, 0xCCFFFFFF.toInt()))
        }
        fun row(icon: String, millis: Long, name: String, day: String) {
            if (millis <= now) return
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
            r.addView(ui.text(icon, 22f), LinearLayout.LayoutParams(dp(36), ViewGroup.LayoutParams.WRAP_CONTENT))
            r.addView(ui.text(clock(millis), 28f, Color.WHITE, true), LinearLayout.LayoutParams(dp(92), ViewGroup.LayoutParams.WRAP_CONTENT))
            val c = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            c.addView(ui.text(name, 15f, Color.WHITE, true))
            if (day.isNotBlank()) c.addView(ui.text(day, 12f, 0xB3FFFFFF.toInt()))
            r.addView(c)
            box.addView(r, ui.lp(top = 12))
        }
        if (p.alarmEnabled("pre")) row("🎒", p.preAtMillis, "Sac et toilettes", p.planDay)
        if (p.alarmEnabled("leave")) row("🚪", p.leaveAtMillis, "Heure de partir", p.planDay)
        if (p.alarmEnabled("lunch")) row("🍽", p.lunchAtMillis, "Retour après le déjeuner", p.lunchDay)
    }

    /** Vacances : coupe les alarmes pendant quelques jours. */
    private fun pauseCard() {
        val today = LocalDate.now()
        val until = LocalDate.ofEpochDay(p.pauseUntilEpochDay)
        val paused = !until.isBefore(today)
        val c = ui.card(content)
        c.addView(ui.text("🏖 Vacances", 18f, ui.ink, true))
        if (paused) {
            c.addView(ui.text("Alarmes en pause jusqu'au ${until.format(weekDay)} (inclus).", 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(10)) })
            c.addView(ui.button("Reprendre les alarmes", true) { pauseUntil(0L) })
        } else {
            c.addView(ui.text("Pas d'école ? Coupe les alarmes sans rien changer d'autre.", 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(10)) })
            val row = LinearLayout(this)
            row.addView(ui.button("Demain") { pauseUntil(today.plusDays(1).toEpochDay()) }, ui.weight(0, 4))
            row.addView(ui.button("1 semaine") { pauseUntil(today.plusDays(7).toEpochDay()) }, ui.weight(4, 4))
            row.addView(ui.button("2 semaines") { pauseUntil(today.plusDays(14).toEpochDay()) }, ui.weight(4, 0))
            c.addView(row)
        }
    }

    private fun pauseUntil(epochDay: Long) {
        p.pauseUntilEpochDay = epochDay
        replan(if (epochDay == 0L) "Alarmes reprises" else "Alarmes en pause")
    }

    private fun alarmSummary(kind: String): String {
        val sound = Sounds.label(p.alarmSound(kind))
        val what = when (kind) {
            "pre" -> "${p.prepMin} min avant le départ"
            "leave" -> "Quand il faut partir"
            else -> "Retour à l'école après la pause"
        }
        return "$what · $sound" + if (p.alarmVibrate(kind)) " · vibreur" else ""
    }

    private fun alarmsCard() {
        val c = ui.card(content)
        c.addView(ui.text("Alarmes", 18f, ui.ink, true))
        c.addView(ui.text("Touche une alarme pour changer son son. « Tester » la joue tout de suite.", 13f, ui.muted).apply { setPadding(0, dp(2), 0, dp(4)) })
        val items = listOf(
            Triple("pre", "🎒", "Sac et toilettes"),
            Triple("leave", "🚪", "Heure de partir"),
            Triple("lunch", "🍽", "Pause déjeuner → retour à l'école")
        )
        items.forEachIndexed { i, (kind, icon, name) ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(12), 0, dp(12))
                setOnClickListener { editAlarm(kind) }
            }
            row.addView(ui.text(icon, 24f), LinearLayout.LayoutParams(dp(40), ViewGroup.LayoutParams.WRAP_CONTENT))
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(ui.text(name, 16f, ui.ink, true))
            info.addView(ui.text(alarmSummary(kind), 13f, ui.muted))
            row.addView(info, ui.weight())
            row.addView(ui.smallChip("Tester") { testAlarm(kind, p.alarmSound(kind), p.alarmVibrate(kind)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { setMargins(dp(8), 0, dp(10), 0) })
            row.addView(Switch(this).apply {
                isChecked = p.alarmEnabled(kind)
                setOnCheckedChangeListener { _, on -> p.setAlarmEnabled(kind, on); replan(null) }
            })
            c.addView(row)
            if (i < items.size - 1) c.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = dp(1)))
        }
    }

    private fun pronoteStatusCard() {
        val c = ui.card(content)
        c.addView(ui.text("Pronote", 18f, ui.ink, true))
        if (p.pronoteLinked) {
            val last = if (p.lastSync > 0) "Synchronisé ${ago(p.lastSync)}" else "Pas encore synchronisé"
            c.addView(ui.text(last, 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(8)) })
            if (p.syncError.isNotEmpty()) c.addView(ui.text(p.syncError, 13f, 0xFFB3261E.toInt()).apply { setPadding(0, 0, 0, dp(8)) })
            c.addView(ui.button("Actualiser devoirs et notes") { syncNow() })
        } else {
            c.addView(ui.text("Connecte Pronote pour voir tes devoirs et tes notes ici.", 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(10)) })
            c.addView(ui.button("Connecter Pronote", true) { connectPronote() })
        }
    }

    private fun ago(ms: Long): String {
        val m = (System.currentTimeMillis() - ms) / 60000
        return when {
            m < 1 -> "à l'instant"
            m < 60 -> "il y a $m min"
            m < 1440 -> "il y a ${m / 60} h"
            else -> "il y a ${m / 1440} j"
        }
    }

    // ================= COURS =================

    private fun upcomingMonday(): LocalDate {
        val t = LocalDate.now()
        return if (t.dayOfWeek.value >= 6) t.plusDays((8 - t.dayOfWeek.value).toLong()) else t.with(DayOfWeek.MONDAY)
    }

    /** Ouvre l'emploi du temps sur le prochain jour d'école. */
    private fun initSelection() {
        var d = LocalDate.now()
        if (LocalTime.now().isAfter(LocalTime.of(17, 55))) d = d.plusDays(1)
        while (d.dayOfWeek.value > 5) d = d.plusDays(1)
        selDay = d.dayOfWeek.value
        selWeek = Timetable.weekOf(d, p.anchorEpochDay)
    }

    private fun coursesTab() {
        val tt = ui.card(content)
        val dayRow = LinearLayout(this)
        val weekRow = LinearLayout(this)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tt.addView(dayRow)
        tt.addView(weekRow, ui.lp(top = 8))
        tt.addView(box, ui.lp(top = 8))

        fun draw() {
            ui.chips(dayRow, days, selDay - 1) { selDay = it + 1; draw() }
            ui.chips(weekRow, listOf("Semaine A", "Semaine B"), if (selWeek == 'A') 0 else 1) { selWeek = if (it == 0) 'A' else 'B'; draw() }
            drawLessons(box)
        }
        draw()
    }

    private fun minutesOf(t: String): Int {
        val (h, m) = t.split(":")
        return h.toInt() * 60 + m.toInt()
    }

    private fun drawLessons(box: LinearLayout) {
        box.removeAllViews()
        val list = Timetable.lessonsFor(selDay, selWeek)
        if (list.isEmpty()) {
            box.addView(ui.text("Pas de cours 🎉", 15f, ui.muted).apply { setPadding(0, dp(12), 0, dp(4)) })
            return
        }
        list.forEachIndexed { i, l ->
            if (i > 0) {
                val gap = minutesOf(l.start) - minutesOf(list[i - 1].end)
                if (gap >= 60) breakRow(box, list[i - 1].end, l.start, gap)
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, dp(7), 0, dp(7))
            }
            row.addView(ui.text("${l.start}\n${l.end}", 13f, ui.muted), LinearLayout.LayoutParams(dp(48), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(View(this).apply { background = ui.rounded(Timetable.color(l.subject), 4) },
                LinearLayout.LayoutParams(dp(6), ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(dp(4), 0, dp(12), 0) })
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(ui.text(l.subject, 16f, ui.ink, true))
            info.addView(ui.text(listOf(l.room, l.teacher, l.group).filter { it.isNotBlank() }.joinToString(" · "), 13f, ui.muted))
            row.addView(info, ui.weight())
            box.addView(row)
        }
    }

    /** Une longue pause entre deux cours (déjeuner). Touche-la pour régler l'alarme de retour. */
    private fun breakRow(box: LinearLayout, from: String, to: String, gap: Int) {
        val lunch = minutesOf(from) >= 12 * 60 && minutesOf(to) <= 14 * 60
        val h = gap / 60
        val m = gap % 60
        val dur = if (m == 0) "${h} h" else "${h} h ${"%02d".format(m)}"
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ui.rounded(if (lunch) ui.greenSoft else ui.chipBg, 14)
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        row.addView(ui.text(if (lunch) "🍽" else "☕", 20f), LinearLayout.LayoutParams(dp(34), ViewGroup.LayoutParams.WRAP_CONTENT))
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(ui.text("${if (lunch) "Pause déjeuner" else "Heure libre"} · $dur", 15f, ui.ink, true))
        info.addView(ui.text("$from – $to", 13f, ui.muted))
        row.addView(info, ui.weight())
        if (lunch) {
            row.addView(ui.text(if (p.alarmEnabled("lunch")) "🔔 Alarme activée" else "🔕 Régler l'alarme", 13f, ui.greenDark, true))
            row.setOnClickListener { editAlarm("lunch") }
        }
        box.addView(row, ui.lp(top = 6).apply { bottomMargin = dp(6) })
    }

    // ================= DEVOIRS =================

    private fun connectCard(what: String) {
        val c = ui.card(content)
        c.addView(ui.text("Connecte Pronote", 18f, ui.ink, true))
        c.addView(ui.text("Pour afficher $what, connecte ton compte Pronote. Ton mot de passe n'est jamais enregistré.", 14f, ui.muted).apply { setPadding(0, dp(4), 0, dp(10)) })
        c.addView(ui.button("Connecter Pronote", true) { connectPronote() })
    }

    private fun syncBar() {
        val c = ui.card(content)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        info.addView(ui.text(if (p.lastSync > 0) "Synchronisé ${ago(p.lastSync)}" else "Pas encore synchronisé", 14f, ui.ink, true))
        if (p.syncError.isNotEmpty()) info.addView(ui.text(p.syncError, 12f, 0xFFB3261E.toInt()))
        row.addView(info, ui.weight())
        row.addView(ui.smallChip("Actualiser") { syncNow() })
        c.addView(row)
    }

    private fun homeworkTab() {
        if (!p.pronoteLinked) { connectCard("tes devoirs"); return }
        syncBar()

        val quiet = ui.card(content, ui.rounded(ui.greenSoft, 16))
        val state = if (Quiet.isQuiet(p)) "En ce moment : mode calme, aucune notification de devoirs." else "Aucune notification de devoirs de ${p.quietStart} h à ${p.quietEnd} h."
        quiet.addView(ui.text("🌙 Droit à la déconnexion", 14f, ui.greenDark, true))
        quiet.addView(ui.text(state, 13f, ui.ink))

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now()
        fun day(ms: Long): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val items = PronoteData.homework(p).filter { !day(it.due).isBefore(today) }
        if (items.isEmpty()) {
            content.addView(ui.text("Aucun devoir à faire 🎉", 16f, ui.muted).apply { setPadding(dp(4), dp(20), 0, 0) })
            return
        }
        for ((d, list) in items.groupBy { day(it.due) }.entries.sortedBy { it.key.toEpochDay() }) {
            val label = when (d) {
                today -> "Pour aujourd'hui"
                today.plusDays(1) -> "Pour demain"
                else -> "Pour ${cap(d.format(longDay))}"
            }
            content.addView(ui.text(label, 14f, ui.muted, true).apply { setPadding(dp(4), dp(16), 0, dp(2)) })
            val c = ui.card(content)
            list.forEachIndexed { i, h ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    setPadding(0, dp(8), 0, dp(8))
                    alpha = if (h.done) 0.5f else 1f
                }
                row.addView(View(this).apply { background = ui.rounded(h.color, 4) },
                    LinearLayout.LayoutParams(dp(6), ViewGroup.LayoutParams.MATCH_PARENT).apply { setMargins(0, 0, dp(12), 0) })
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(ui.text(h.subject + if (h.done) "  ✓ Fait" else "", 16f, ui.ink, true))
                info.addView(ui.text(h.text.ifBlank { "(pas de description)" }, 14f, ui.ink))
                row.addView(info, ui.weight())
                c.addView(row)
                if (i < list.size - 1) c.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = dp(1)))
            }
        }
    }

    // ================= NOTES =================

    private fun gradesTab() {
        if (!p.pronoteLinked) { connectCard("tes notes"); return }
        syncBar()

        if (p.overallAvg.isNotEmpty()) {
            val c = ui.card(content)
            c.addView(ui.text("Moyenne générale", 13f, ui.muted))
            val r = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM }
            r.addView(ui.text(p.overallAvg, 36f, ui.greenDark, true))
            r.addView(ui.text(" /20", 16f, ui.muted).apply { setPadding(0, 0, 0, dp(6)) })
            c.addView(r)
            if (p.classAvg.isNotEmpty() && p.classAvg != "—") c.addView(ui.text("Moyenne de la classe : ${p.classAvg}", 13f, ui.muted))
        }

        val avgs = PronoteData.averages(p)
        if (avgs.isNotEmpty()) {
            content.addView(ui.text("Moyennes par matière", 14f, ui.muted, true).apply { setPadding(dp(4), dp(16), 0, dp(2)) })
            val c = ui.card(content)
            avgs.forEachIndexed { i, a ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(9), 0, dp(9)) }
                row.addView(ui.text(a.subject, 15f, ui.ink), ui.weight())
                row.addView(ui.text("classe ${a.klass}", 12f, ui.muted).apply { setPadding(0, 0, dp(12), 0) })
                row.addView(ui.text(a.student, 17f, ui.greenDark, true))
                c.addView(row)
                if (i < avgs.size - 1) c.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = dp(1)))
            }
        }

        val gs = PronoteData.grades(p)
        if (gs.isEmpty()) {
            if (avgs.isEmpty()) content.addView(ui.text("Pas encore de notes.", 16f, ui.muted).apply { setPadding(dp(4), dp(20), 0, 0) })
            return
        }
        content.addView(ui.text("Dernières notes", 14f, ui.muted, true).apply { setPadding(dp(4), dp(16), 0, dp(2)) })
        val c = ui.card(content)
        gs.forEachIndexed { i, g ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, dp(10)) }
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(ui.text(g.subject, 16f, ui.ink, true))
            val date = Instant.ofEpochMilli(g.date).atZone(ZoneId.systemDefault()).toLocalDate().format(shortDay)
            val extra = listOf(date, "coef. ${g.coef}", "classe ${g.klass}").joinToString(" · ")
            info.addView(ui.text(extra, 12f, ui.muted))
            if (g.comment.isNotBlank()) info.addView(ui.text(g.comment, 13f, ui.ink))
            row.addView(info, ui.weight())
            row.addView(ui.text("${g.value}/${g.outOf}", 18f, ui.greenDark, true))
            c.addView(row)
            if (i < gs.size - 1) c.addView(View(this).apply { setBackgroundColor(ui.line) }, ui.lp(h = dp(1)))
        }
    }

    // ================= RÉGLAGES =================

    private fun section(title: String) = ui.text(title, 13f, ui.muted).apply { setPadding(0, dp(16), 0, dp(2)) }

    private fun settingsTab() {
        // --- Pronote ---
        val pn = ui.card(content)
        pn.addView(ui.text("Pronote", 18f, ui.ink, true))
        if (p.pronoteLinked) {
            pn.addView(ui.text("Connecté ✓ · ${if (p.lastSync > 0) "synchronisé ${ago(p.lastSync)}" else "pas encore synchronisé"}", 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(8)) })
            if (p.syncError.isNotEmpty()) pn.addView(ui.text(p.syncError, 13f, 0xFFB3261E.toInt()).apply { setPadding(0, 0, 0, dp(8)) })
            pn.addView(ui.button("Actualiser maintenant") { syncNow() })
            pn.addView(ui.button("Se déconnecter de Pronote") {
                AlertDialog.Builder(this).setTitle("Se déconnecter ?")
                    .setMessage("Les devoirs et notes enregistrés seront effacés de l'appli.")
                    .setPositiveButton("Se déconnecter") { _, _ -> p.clearPronote(); render() }
                    .setNegativeButton("Annuler", null).show()
            }, ui.lp(top = 8))
        } else {
            pn.addView(ui.text("Pas connecté. Connecte-toi avec ton identifiant Pronote.", 14f, ui.muted).apply { setPadding(0, dp(2), 0, dp(10)) })
            pn.addView(ui.button("Connecter Pronote", true) { connectPronote() })
        }

        // --- Trajet ---
        val c = ui.card(content)
        c.addView(ui.text("Trajet et alarmes", 18f, ui.ink, true))

        c.addView(section("École"))
        c.addView(ui.text(if (p.schoolLat.isNaN()) "Pas encore choisie" else p.schoolAddress, 16f, ui.ink, true))
        val schoolBtns = LinearLayout(this)
        schoolBtns.addView(ui.button("Autour de moi") { findNearby() }, ui.weight(0, 6))
        schoolBtns.addView(ui.button("Chercher par nom") { searchByName() }, ui.weight(6, 0))
        c.addView(schoolBtns, ui.lp(top = 8))

        c.addView(section("Maison"))
        c.addView(ui.text(if (p.homeLat.isNaN()) "Pas encore enregistrée" else "Enregistrée ✓", 16f, ui.ink, true))
        c.addView(ui.button("Je suis chez moi") { setHomeHere() }, ui.lp(top = 8))

        c.addView(section("Je vais à l'école"))
        val modeRow = LinearLayout(this)
        c.addView(modeRow, ui.lp(top = 4))
        ui.chips(modeRow, listOf("À pied", "Scooter"), if (scooter) 1 else 0) { savePrefs(); scooter = it == 1; savePrefs(); render(); replan(null) }

        val ref = upcomingMonday()
        c.addView(section("La semaine du ${ref.format(weekDay)} est…"))
        val anchorRow = LinearLayout(this)
        c.addView(anchorRow, ui.lp(top = 4))
        val cur = Timetable.weekOf(ref, p.anchorEpochDay)
        ui.chips(anchorRow, listOf("Semaine A", "Semaine B"), if (cur == 'A') 0 else 1) { i ->
            savePrefs()
            p.anchorEpochDay = if (i == 0) ref.toEpochDay() else ref.minusDays(7).toEpochDay()
            initSelection()
            render()
            replan(null)
        }

        fun field(label: String, hint: String, value: String): EditText {
            c.addView(section(label))
            return ui.numberField(hint, value).also { c.addView(it) }
        }
        fSpeed = field("Vitesse du scooter (km/h)", "15", p.scooterKmh.toString())
        fTraffic = field("Marge de circulation (% ajoutés au trajet)", "15", p.trafficPct.toString())
        fBuffer = field("Arriver en avance (minutes)", "5", p.bufferMin.toString())
        fRadius = field("Sonner seulement à moins de … mètres de la maison", "300", p.radiusM.toString())

        // --- Droit à la déconnexion ---
        val q = ui.card(content)
        q.addView(ui.text("🌙 Droit à la déconnexion", 18f, ui.ink, true))
        q.addView(ui.text("Aucune notification de nouveaux devoirs pendant ces heures. Ils t'attendent le lendemain.", 13f, ui.muted).apply { setPadding(0, dp(2), 0, dp(4)) })
        q.addView(section("À partir de (heure)"))
        fQuietStart = ui.numberField("20", p.quietStart.toString()).also { q.addView(it) }
        q.addView(section("Jusqu'à (heure)"))
        fQuietEnd = ui.numberField("7", p.quietEnd.toString()).also { q.addView(it) }

        content.addView(ui.button("Enregistrer et mettre à jour les alarmes", true) { savePrefs(); replan("Alarmes mises à jour") }, ui.lp(top = 16))

        val more = ui.card(content)
        more.addView(ui.button("Autoriser la position « tout le temps »") { askBackgroundLocation() })
        more.addView(ui.button("Rechercher une mise à jour") { checkUpdate() }, ui.lp(top = 8))
        more.addView(ui.text("Version ${versionLabel()}", 12f, ui.muted).apply { setPadding(0, dp(8), 0, 0) })
    }

    private fun savePrefs() {
        p.mode = if (scooter) "scooter" else "foot"
        fSpeed?.let { p.scooterKmh = it.text.toString().toIntOrNull() ?: 15 }
        fTraffic?.let { p.trafficPct = it.text.toString().toIntOrNull() ?: 15 }
        fBuffer?.let { p.bufferMin = it.text.toString().toIntOrNull() ?: 5 }
        fRadius?.let { p.radiusM = it.text.toString().toIntOrNull() ?: 300 }
        fQuietStart?.let { p.quietStart = (it.text.toString().toIntOrNull() ?: 20).coerceIn(0, 23) }
        fQuietEnd?.let { p.quietEnd = (it.text.toString().toIntOrNull() ?: 7).coerceIn(0, 23) }
    }

    private fun versionLabel(): String =
        try { packageManager.getPackageInfo(packageName, 0).versionName ?: "?" } catch (e: Exception) { "?" }

    @Suppress("DEPRECATION")
    private fun versionCode(): Long = try {
        val i = packageManager.getPackageInfo(packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) i.longVersionCode else i.versionCode.toLong()
    } catch (e: Exception) { 0L }

    // ================= PRONOTE =================

    private fun connectQr() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), 0)
        }
        box.addView(ui.text(
            "Sur un ordinateur, ouvre Pronote :\n" +
                "1. Mon compte → Application mobile\n" +
                "2. Génère le QR code et choisis un code à 4 chiffres\n\n" +
                "Entre ce code ci-dessous, puis scanne le QR code avec ce téléphone.", 14f, ui.ink))
        box.addView(ui.text("3500009h.index-education.net/pronote/eleve.html", 12f, ui.muted).apply { setPadding(0, dp(8), 0, dp(8)) })
        val pin = EditText(this).apply {
            hint = "Code à 4 chiffres"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(android.text.InputFilter.LengthFilter(4))
        }
        box.addView(pin)
        AlertDialog.Builder(this)
            .setTitle("Connecter Pronote")
            .setView(box)
            .setPositiveButton("Scanner le QR code") { _, _ ->
                val code = pin.text.toString()
                if (code.length != 4) toast("Entre le code à 4 chiffres", true) else scanQr(code)
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** Connexion avec l'identifiant et le mot de passe Pronote (le mot de passe n'est pas enregistré). */
    private fun connectPronote() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), 0)
        }
        box.addView(ui.text("Entre ton identifiant et ton mot de passe Pronote. Le mot de passe sert une seule fois et n'est pas enregistré.", 14f, ui.ink))
        val url = EditText(this).apply {
            setText("https://3500009h.index-education.net/pronote/eleve.html")
            textSize = 13f
            inputType = InputType.TYPE_TEXT_VARIATION_URI
        }
        val user = EditText(this).apply { hint = "Identifiant"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS }
        val pass = EditText(this).apply { hint = "Mot de passe"; inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
        box.addView(ui.text("Adresse de Pronote", 12f, ui.muted).apply { setPadding(0, dp(10), 0, 0) })
        box.addView(url)
        box.addView(user)
        box.addView(pass)
        AlertDialog.Builder(this)
            .setTitle("Connecter Pronote")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Se connecter") { _, _ ->
                val u = user.text.toString()
                val pw = pass.text.toString()
                if (u.isBlank() || pw.isEmpty()) toast("Entre ton identifiant et ton mot de passe", true)
                else background("Connexion à Pronote…") {
                    val err = PronoteSync.loginWithPassword(this, url.text.toString(), u, pw)
                    runOnUiThread {
                        toast(if (err.isEmpty()) "Pronote connecté ✓" else err, true)
                        render()
                    }
                }
            }
            .setNeutralButton("Avec un QR code", { _, _ -> connectQr() })
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun scanQr(pin: String) {
        val options = GmsBarcodeScannerOptions.Builder().setBarcodeFormats(Barcode.FORMAT_QR_CODE).build()
        GmsBarcodeScanning.getClient(this, options).startScan()
            .addOnSuccessListener { b ->
                val raw = b.rawValue
                if (raw.isNullOrBlank()) toast("QR code illisible", true) else loginQr(raw, pin)
            }
            .addOnFailureListener { toast("Scan impossible : ${it.message}", true) }
    }

    private fun loginQr(qr: String, pin: String) {
        background("Connexion à Pronote…") {
            val err = PronoteSync.loginWithQr(this, qr, pin)
            runOnUiThread {
                toast(if (err.isEmpty()) "Pronote connecté ✓" else err, true)
                render()
            }
        }
    }

    private fun syncNow() {
        background("Synchronisation…") {
            val err = PronoteSync.sync(this)
            runOnUiThread {
                toast(if (err.isEmpty()) "À jour ✓" else err, true)
                render()
            }
        }
    }

    // ================= ALARMES : éditeur et test =================

    private fun testAlarm(kind: String, sound: String, vibrate: Boolean) {
        toast("Test en cours…")
        Thread {
            Notifier.fire(this, kind, p, true)
            Sounds.play(this, sound, vibrate)
        }.start()
    }

    private fun editAlarm(kind: String) {
        val title = when (kind) {
            "pre" -> "🎒 Sac et toilettes"
            "leave" -> "🚪 Heure de partir"
            else -> "🍽 Retour à l'école après la pause"
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
        }
        val on = Switch(this).apply { text = "Alarme activée"; isChecked = p.alarmEnabled(kind); textSize = 16f }
        box.addView(on)

        var minutes: EditText? = null
        if (kind == "pre") {
            box.addView(ui.text("Minutes avant le départ", 13f, ui.muted).apply { setPadding(0, dp(14), 0, 0) })
            minutes = ui.numberField("10", p.prepMin.toString())
            box.addView(minutes)
        }

        box.addView(ui.text("Son", 13f, ui.muted).apply { setPadding(0, dp(14), 0, dp(4)) })
        val group = RadioGroup(this)
        val ids = HashMap<String, Int>()
        for (key in Sounds.KEYS) {
            val rb = RadioButton(this).apply {
                text = Sounds.describe(key)
                id = View.generateViewId()
                textSize = 15f
            }
            ids[key] = rb.id
            group.addView(rb)
        }
        group.check(ids[p.alarmSound(kind)] ?: ids.getValue("ting"))
        box.addView(group)

        val vib = CheckBox(this).apply { text = "Vibreur"; isChecked = p.alarmVibrate(kind); textSize = 15f }
        box.addView(vib)

        fun chosenSound(): String = ids.entries.firstOrNull { it.value == group.checkedRadioButtonId }?.key ?: "ting"

        val dlg = AlertDialog.Builder(this)
            .setTitle(title)
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Enregistrer") { _, _ ->
                p.setAlarmEnabled(kind, on.isChecked)
                p.setAlarmSound(kind, chosenSound())
                p.setAlarmVibrate(kind, vib.isChecked)
                minutes?.let { p.prepMin = it.text.toString().toIntOrNull() ?: 10 }
                replan("Enregistré")
            }
            .setNegativeButton("Annuler", null)
            .setNeutralButton("Tester", null)
            .create()
        dlg.show()
        // Le dialogue reste ouvert pendant le test
        dlg.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { testAlarm(kind, chosenSound(), vib.isChecked) }
    }

    // ================= Permissions et position =================

    private fun hasLocation() =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    private fun askBasicPermissions() {
        val need = ArrayList<String>()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) need.add(Manifest.permission.POST_NOTIFICATIONS)
        if (!hasLocation()) {
            need.add(Manifest.permission.ACCESS_FINE_LOCATION)
            need.add(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    private fun askBackgroundLocation() {
        if (!hasLocation()) { askBasicPermissions(); return }
        if (Build.VERSION.SDK_INT >= 29) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION), 2)
        }
    }

    private fun withLocation(then: (Double, Double) -> Unit) {
        if (!hasLocation()) {
            askBasicPermissions()
            toast("Autorise la position, puis réessaie")
            return
        }
        toast("Recherche de ta position…")
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
            .addOnSuccessListener { loc ->
                if (loc == null) toast("Position introuvable") else then(loc.latitude, loc.longitude)
            }
            .addOnFailureListener { toast("Position introuvable") }
    }

    private fun setHomeHere() = withLocation { lat, lon ->
        p.homeLat = lat
        p.homeLon = lon
        render()
        replan("Maison enregistrée")
    }

    // ================= École =================

    private fun findNearby() = withLocation { lat, lon ->
        background("Recherche des écoles proches…") {
            val list = SchoolFinder.nearby(lat, lon)
            runOnUiThread { showSchools(list, "Aucune école à moins de 4 km. Cherche par nom.") }
        }
    }

    private fun searchByName() {
        val input = EditText(this).apply { setText("Honoré de Balzac, Kénitra") }
        AlertDialog.Builder(this)
            .setTitle("Nom de l'école et ville")
            .setView(input)
            .setPositiveButton("Chercher") { _, _ ->
                val q = input.text.toString().trim()
                if (q.isNotEmpty()) background("Recherche…") {
                    val list = SchoolFinder.search(q)
                    runOnUiThread { showSchools(list, "Rien trouvé. Essaie une autre orthographe ou ajoute la ville.") }
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun showSchools(list: List<School>, emptyMsg: String) {
        if (list.isEmpty()) { toast(emptyMsg, true); return }
        val labels = list.map { s ->
            s.name + (s.distM?.let { "  (${if (it >= 1000) "%.1f km".format(it / 1000.0) else "$it m"})" } ?: "")
        }
        AlertDialog.Builder(this)
            .setTitle("Choisis ton école")
            .setItems(labels.toTypedArray()) { _, i ->
                val s = list[i]
                p.schoolAddress = s.name
                p.schoolLat = s.lat
                p.schoolLon = s.lon
                render()
                replan("École enregistrée")
            }
            .show()
    }

    // ================= Planification et mises à jour =================

    /** Recalcule et reprogramme les alarmes en arrière-plan, puis rafraîchit l'écran. */
    private fun replan(done: String?) {
        Thread {
            Planner.run(this)
            runOnUiThread {
                if (done != null) toast(done)
                render()
            }
        }.start()
    }

    private fun checkUpdate() {
        background("Vérification…") {
            var msg: String
            var url: String? = null
            try {
                val tag = JSONObject(Net.get("https://api.github.com/repos/$repo/releases/latest")).getString("tag_name")
                val latest = tag.filter { it.isDigit() }.toLongOrNull() ?: 0L
                if (latest > versionCode()) {
                    msg = "Mise à jour disponible (version $latest). Téléchargement…"
                    url = "https://github.com/$repo/releases/latest/download/app-debug.apk"
                } else {
                    msg = "Tu as la dernière version."
                }
            } catch (e: Exception) {
                msg = "Vérification impossible : ${e.message}"
            }
            val finalMsg = msg
            val finalUrl = url
            runOnUiThread {
                toast(finalMsg, true)
                finalUrl?.let { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(it))) }
            }
        }
    }

    private fun background(message: String, work: () -> Unit) {
        toast(message)
        Thread {
            try {
                work()
            } catch (e: Exception) {
                runOnUiThread { toast("Erreur : ${e.message}", true) }
            }
        }.start()
    }
}
