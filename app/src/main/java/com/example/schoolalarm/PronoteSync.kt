package com.example.schoolalarm

import android.content.Context
import android.graphics.Color
import ink.literate.pawnote.api.assignmentsFromIntervals
import ink.literate.pawnote.api.gradesOverview
import ink.literate.pawnote.api.helpers.loginCredentials
import ink.literate.pawnote.api.helpers.loginQrCode
import ink.literate.pawnote.api.helpers.loginToken
import ink.literate.pawnote.models.AccountKind
import ink.literate.pawnote.models.CredentialsAuth
import ink.literate.pawnote.models.GradeValue
import ink.literate.pawnote.models.QrInfo
import ink.literate.pawnote.models.RefreshInformation
import ink.literate.pawnote.models.SessionHandle
import kotlinx.coroutines.runBlocking
import kotlinx.datetime.toJavaLocalDateTime
import kotlinx.datetime.toKotlinLocalDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

data class Hw(val id: String, val subject: String, val text: String, val due: Long, val done: Boolean, val color: Int)
data class Gr(val subject: String, val value: String, val outOf: String, val date: Long, val klass: String, val coef: String, val comment: String)
data class Avg(val subject: String, val student: String, val klass: String)

/** Reads the data saved by the last sync. */
object PronoteData {
    private fun arr(s: String) = try { JSONArray(s.ifEmpty { "[]" }) } catch (e: Exception) { JSONArray() }

    private fun color(hex: String): Int = try { Color.parseColor(hex) } catch (e: Exception) { 0xFF9AA5B1.toInt() }

    fun homework(p: Prefs): List<Hw> {
        val a = arr(p.hwJson)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Hw(o.getString("id"), o.getString("subject"), o.getString("text"), o.getLong("due"), o.getBoolean("done"), color(o.optString("color")))
        }
    }

    fun grades(p: Prefs): List<Gr> {
        val a = arr(p.gradesJson)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Gr(o.getString("subject"), o.getString("value"), o.getString("outOf"), o.getLong("date"),
                o.getString("klass"), o.getString("coef"), o.optString("comment"))
        }
    }

    fun averages(p: Prefs): List<Avg> {
        val a = arr(p.avgJson)
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Avg(o.getString("subject"), o.getString("student"), o.getString("klass"))
        }
    }
}

/** "Droit à la déconnexion": between [Prefs.quietStart] and [Prefs.quietEnd] no homework alert is sent. */
object Quiet {
    fun isQuiet(p: Prefs, now: LocalTime = LocalTime.now()): Boolean {
        val s = LocalTime.of(p.quietStart.coerceIn(0, 23), 0)
        val e = LocalTime.of(p.quietEnd.coerceIn(0, 23), 0)
        return if (s.isAfter(e)) !now.isBefore(s) || now.isBefore(e)
        else !now.isBefore(s) && now.isBefore(e)
    }
}

object PronoteSync {
    private val lock = Any()

    /** Logs in with the QR code (and its 4-digit code). Returns "" on success, otherwise a French error. */
    fun loginWithQr(ctx: Context, qrText: String, pin: String): String = synchronized(lock) {
        val p = Prefs(ctx)
        try {
            val qr = Json.parseToJsonElement(qrText).jsonObject
            val res = runBlocking { loginQrCode(QrInfo(deviceUUID = p.deviceUuid, pin = pin, qr = qr)) }
            save(p, res.refreshInfo)
            p.lastSync = 0L // the first sync after linking does not send alerts for old homework
            fetch(ctx, p, res.session)
            p.syncError = ""
            ""
        } catch (e: Exception) {
            val m = explain(e)
            p.syncError = m
            m
        }
    }

    /** Logs in with the Pronote username and password. The password is used once and never stored. */
    fun loginWithPassword(ctx: Context, url: String, user: String, password: String): String = synchronized(lock) {
        val p = Prefs(ctx)
        try {
            // The library wants the address of the login page, e.g. https://xxxx.index-education.net/pronote/eleve.html
            val clean = url.trim().let { if (it.contains(".html")) it else it.trimEnd('/') + "/eleve.html" }
            val auth = CredentialsAuth(
                url = clean,
                username = user.trim(),
                password = password,
                kind = AccountKind.STUDENT,
                deviceUUID = p.deviceUuid
            )
            val res = runBlocking { loginCredentials(auth) }
            save(p, res.refreshInfo)
            p.lastSync = 0L
            fetch(ctx, p, res.session)
            p.syncError = ""
            ""
        } catch (e: Exception) {
            val m = explain(e)
            p.syncError = m
            m
        }
    }

    /** Refreshes homework and grades. Returns "" on success (or when nothing is linked). */
    fun sync(ctx: Context): String = synchronized(lock) {
        val p = Prefs(ctx)
        if (!p.pronoteLinked) return ""
        try {
            val auth = CredentialsAuth(
                url = p.pnUrl,
                username = p.pnUser,
                token = p.pnToken,
                kind = AccountKind.STUDENT,
                deviceUUID = p.deviceUuid,
                navigatorIdentifier = p.pnNav.ifEmpty { null }
            )
            val res = runBlocking { loginToken(auth) }
            save(p, res.refreshInfo) // the token changes at every login
            fetch(ctx, p, res.session)
            p.syncError = ""
            ""
        } catch (e: Exception) {
            val m = explain(e)
            p.syncError = m
            m
        }
    }

    private fun save(p: Prefs, r: RefreshInformation) {
        p.pnUrl = r.url
        p.pnUser = r.username
        p.pnToken = r.token
        p.pnNav = r.navigatorIdentifier ?: ""
    }

    private fun explain(e: Exception): String {
        val name = e.javaClass.simpleName
        return when {
            name.contains("BadCredentials") -> "Identifiant ou mot de passe refusé."
            name.contains("Security") -> "Pronote demande une validation de sécurité sur ton compte."
            else -> "Connexion à Pronote impossible ($name : ${e.message ?: "?"})"
        }
    }

    private fun millis(d: kotlinx.datetime.LocalDateTime): Long =
        d.toJavaLocalDateTime().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun fmt(v: GradeValue?): String {
        val x = v?.points ?: return "—"
        val s = if (x == Math.floor(x)) x.toInt().toString() else "%.2f".format(x).trimEnd('0').trimEnd('.')
        return s.replace('.', ',')
    }

    private fun fetch(ctx: Context, p: Prefs, s: SessionHandle) {
        val first = p.lastSync == 0L
        val now = LocalDateTime.now()
        val errors = ArrayList<String>()

        runCatching {
            val from = now.toLocalDate().atStartOfDay().toKotlinLocalDateTime()
            val to = now.plusDays(30).toKotlinLocalDateTime()
            val list = runBlocking { assignmentsFromIntervals(s, from, to) }
            val out = JSONArray()
            for (a in list.sortedBy { it.deadline }) {
                out.put(JSONObject()
                    .put("id", a.id)
                    .put("subject", a.subject.name)
                    .put("text", a.description.replace(Regex("<[^>]*>"), " ").replace(Regex("\\s+"), " ").trim())
                    .put("due", millis(a.deadline))
                    .put("done", a.done)
                    .put("color", a.backgroundColor))
            }
            p.hwJson = out.toString()
        }.onFailure { errors.add("devoirs : ${it.message}") }

        runCatching {
            val periods = s.instance.periods
            val period = periods.firstOrNull {
                !now.isBefore(it.startDate.toJavaLocalDateTime()) && !now.isAfter(it.endDate.toJavaLocalDateTime())
            } ?: periods.lastOrNull()
            if (period != null) {
                val o = runBlocking { gradesOverview(s.information, period) }
                val gs = JSONArray()
                for (g in o.grades.sortedByDescending { it.date }) {
                    gs.put(JSONObject()
                        .put("subject", g.subject.name)
                        .put("value", fmt(g.value))
                        .put("outOf", fmt(g.outOf))
                        .put("date", millis(g.date))
                        .put("klass", fmt(g.average))
                        .put("coef", g.coefficient.toString().removeSuffix(".0"))
                        .put("comment", g.comment))
                }
                p.gradesJson = gs.toString()
                val av = JSONArray()
                for (a in o.subjectsAverages) {
                    av.put(JSONObject().put("subject", a.subject.name).put("student", fmt(a.student)).put("klass", fmt(a.classAverage)))
                }
                p.avgJson = av.toString()
                p.overallAvg = fmt(o.overallAverage)
                p.classAvg = fmt(o.classAverage)
            }
        }.onFailure { errors.add("notes : ${it.message}") }

        if (errors.size == 2) error(errors.joinToString(" / "))
        p.lastSync = System.currentTimeMillis()
        HomeworkAlerts.check(ctx, p, first)
    }
}

/** Sends a notification for new homework, except during the quiet hours. */
object HomeworkAlerts {
    fun check(ctx: Context, p: Prefs, firstSync: Boolean) {
        val now = System.currentTimeMillis()
        val open = PronoteData.homework(p).filter { !it.done && it.due >= now - 86_400_000L }
        val known = p.notifiedHw.split(",").filter { it.isNotEmpty() }.toSet()
        val fresh = open.filter { it.id !in known }
        if (fresh.isEmpty()) return
        // Right after linking, only remember what is already there
        if (!firstSync) {
            // Quiet hours: wait, they will be announced by the first sync after they end
            if (Quiet.isQuiet(p)) return
            Notifier.homework(ctx, fresh)
        }
        p.notifiedHw = (known + fresh.map { it.id }).joinToString(",")
    }
}
