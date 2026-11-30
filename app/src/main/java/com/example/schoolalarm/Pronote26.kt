package com.example.schoolalarm

import ink.literate.pawnote.api.SessionInfoParams
import ink.literate.pawnote.api.helpers.clearURL
import ink.literate.pawnote.api.helpers.finishLoginManually
import ink.literate.pawnote.api.helpers.hasSecurityModal
import ink.literate.pawnote.api.helpers.switchToAuthKey
import ink.literate.pawnote.api.instanceParameters
import ink.literate.pawnote.api.private.AES
import ink.literate.pawnote.api.private.IdentifyResponse
import ink.literate.pawnote.api.private.authenticate
import ink.literate.pawnote.core.RequestFN
import ink.literate.pawnote.decoders.decodeAuthenticationQr
import ink.literate.pawnote.decoders.decodeSessionInformation
import ink.literate.pawnote.encoders.encodeAccountKindToPath
import ink.literate.pawnote.models.AccountKind
import ink.literate.pawnote.models.LoginResult
import ink.literate.pawnote.models.SessionInformation
import io.ktor.client.HttpClient
import io.ktor.client.request.cookie
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.ktor.http.Url
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.security.MessageDigest

/**
 * Pronote 2026 compatible login (the Pawnote.kt 1.0.0 library is from 2024).
 * Changes ported from the maintained fork of the JS Pawnote library:
 *  - the page's `Start({...});}` is read by matching braces instead of looking for `)}catch`
 *  - the challenge is simply encrypted (no decrypt / unscramble step)
 *  - the key always uses the lowercase username
 *  - the saved token is sent in `loginTokenSAV`
 */
@OptIn(ExperimentalStdlibApi::class)
object Pronote26 {
    private val baseParams = mapOf("fd" to "1", "login" to "true")

    /** Turns the page's relaxed JS object (unquoted keys, single quotes) into JSON, outside of strings only. */
    private fun relaxedToJson(s: String): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '"' || c == '\'') {
                val q = c
                out.append('"')
                i++
                while (i < s.length && s[i] != q) {
                    if (s[i] == '\\' && i + 1 < s.length) {
                        if (s[i + 1] == '\'') out.append('\'') else out.append(s[i]).append(s[i + 1])
                        i += 2
                    } else {
                        if (s[i] == '"') out.append("\\\"") else out.append(s[i])
                        i++
                    }
                }
                out.append('"')
                i++
            } else if (c.isLetterOrDigit() || c == '_') {
                var j = i
                while (j < s.length && (s[j].isLetterOrDigit() || s[j] == '_')) j++
                val word = s.substring(i, j)
                if (j < s.length && s[j] == ':') out.append('"').append(word).append('"') else out.append(word)
                i = j
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }

    private suspend fun fetchInfo(
        base: String, kind: AccountKind, params: Map<String, String>, cookies: Map<String, String>
    ): SessionInformation {
        val client = HttpClient { followRedirects = false }
        val content = try {
            client.get(Url(base + "/" + encodeAccountKindToPath(kind))) {
                url { params.forEach { (k, v) -> parameters.append(k, v) } }
                cookies.forEach { (k, v) -> cookie(k, v) }
            }.bodyAsText()
        } finally {
            client.close()
        }
        val cleaned = content.replace(" ", "").replace("\n", "").replace("\r", "")
        val from = "Start({"
        val start = cleaned.indexOf(from)
        if (start == -1) {
            val why = when {
                content.contains("Votre adresse IP est provisoirement suspendue") -> "adresse IP suspendue par Pronote, réessaie plus tard"
                content.contains("momentanément indisponible") -> "Pronote est momentanément indisponible"
                content.contains("pas disponible") -> "Pronote n'est pas disponible"
                else -> "page inattendue: " + cleaned.take(120)
            }
            error("Pronote : $why")
        }
        val opening = start + from.length - 1
        var depth = 0
        var inStr = false
        var quote = ' '
        var end = -1
        var i = opening
        while (i < cleaned.length) {
            val ch = cleaned[i]
            if (inStr) {
                if (ch == '\\') i++ else if (ch == quote) inStr = false
            } else if (ch == '"' || ch == '\'') {
                inStr = true; quote = ch
            } else if (ch == '{') depth++
            else if (ch == '}') {
                depth--
                if (depth == 0) { end = i + 1; break }
            }
            i++
        }
        if (end == -1) error("Pronote : fin des données de session introuvable")
        val relaxed = cleaned.substring(opening, end)
        try {
            val obj = Json { isLenient = true }.parseToJsonElement(relaxedToJson(relaxed)).jsonObject
            return decodeSessionInformation(obj, base)
        } catch (e: Exception) {
            error("Pronote : données de session illisibles (${e.javaClass.simpleName}: ${e.message?.take(160)}) clés=" +
                relaxed.take(160))
        }
    }

    private suspend fun identify(
        s: SessionInformation, user: String, uuid: String,
        firstMobile: Boolean, reuse: Boolean, fromQr: Boolean, tokenSav: String
    ): IdentifyResponse {
        val req = buildJsonObject {
            putJsonObject("donnees") {
                put("genreConnexion", 0)
                put("genreEspace", s.accountKind.code)
                put("identifiant", user)
                put("pourEnt", false)
                put("enConnexionAuto", false)
                put("enConnexionAppliMobile", reuse)
                put("demandeConnexionAuto", false)
                put("demandeConnexionAppliMobile", firstMobile)
                put("demandeConnexionAppliMobileJeton", fromQr)
                put("uuidAppliMobile", uuid)
                put("loginTokenSAV", tokenSav)
                putJsonObject("informationsAppareil") {
                    put("modele", "iPhone18,3")
                    put("platforme", "iOS")
                }
            }
        }
        val response = RequestFN(s, "Identification", Json.encodeToString(JsonObject.serializer(), req)).send()
        val data = Json.parseToJsonElement(response.data).jsonObject["donnees"]!!.jsonObject
        return IdentifyResponse(
            modeCompLog = data["modeCompLog"]?.jsonPrimitive?.int ?: 0,
            modeCompMdp = data["modeCompMdp"]?.jsonPrimitive?.int ?: 0,
            login = data["login"]?.jsonPrimitive?.content,
            alea = data["alea"]?.jsonPrimitive?.content,
            challenge = data["challenge"]!!.jsonPrimitive.content
        )
    }

    private fun middlewareKey(identity: IdentifyResponse, user: String, mod: String): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
            .digest("${identity.alea ?: ""}$mod".toByteArray())
            .toHexString(HexFormat.UpperCase)
        return (user.lowercase() + hash).toByteArray()
    }

    /** Shared end of every login: challenge, authentication, key switch. */
    private suspend fun finish(
        base: String, info: SessionInformation, user: String, identity: IdentifyResponse, secret: String,
        nav: String?
    ): Triple<SessionInformation, JsonObject, ByteArray> {
        val key = middlewareKey(identity, user, secret)
        val challenge = AES.encrypt(identity.challenge.toByteArray(), key, info.aesIV.hexToByteArray())
        val authentication = authenticate(info, challenge)
        val finalInfo = switchToAuthKey(info, authentication, key)
        return Triple(finalInfo, authentication, key)
    }

    suspend fun loginCredentials(
        url: String, user: String, password: String, uuid: String, nav: String?
    ): LoginResult {
        val base = clearURL(url)
        val info = fetchInfo(base, AccountKind.STUDENT,
            baseParams + ("bydlg" to "A6ABB224-12DD-4E31-AD3E-8A39A1C2C335"), emptyMap())
        val instance = instanceParameters(info, nav)
        val identity = identify(info, user, uuid, firstMobile = true, reuse = false, fromQr = false, tokenSav = "")
        val (finalInfo, authentication, _) = finish(base, info, user, identity, password, nav)
        if (hasSecurityModal(authentication)) {
            val token = authentication["jetonConnexionAppliMobile"]!!.jsonPrimitive.content
            return loginToken(base, identity.login ?: user, token, uuid, instance.navigatorIdentifier)
        }
        return finishLoginManually(base, finalInfo, instance, authentication, identity, user)
    }

    suspend fun loginToken(
        url: String, user: String, token: String, uuid: String, nav: String?
    ): LoginResult {
        val base = clearURL(url)
        val info = fetchInfo(base, AccountKind.STUDENT, baseParams, mapOf("appliMobile" to "1"))
        val instance = instanceParameters(info, nav)
        val identity = identify(info, user, uuid, firstMobile = false, reuse = true, fromQr = false, tokenSav = token)
        val u = if (identity.modeCompLog == 1) user.lowercase() else user
        val t = if (identity.modeCompMdp == 1) token.lowercase() else token
        val (finalInfo, authentication, _) = finish(base, info, u, identity, t, nav)
        if (hasSecurityModal(authentication)) error("Pronote demande une validation de sécurité sur ton compte.")
        return finishLoginManually(base, finalInfo, instance, authentication, identity, user)
    }

    suspend fun loginQr(qrObj: JsonObject, pin: String, uuid: String, nav: String?): LoginResult {
        val qr = decodeAuthenticationQr(qrObj)
        val pinBytes = pin.toByteArray()
        val user = AES.decrypt(qr.username.hexToByteArray(), pinBytes, ByteArray(0)).decodeToString()
        val token = AES.decrypt(qr.token.hexToByteArray(), pinBytes, ByteArray(0)).decodeToString()
        val base = qr.url
        val info = fetchInfo(base, qr.kind, baseParams, mapOf("appliMobile" to "1"))
        val instance = instanceParameters(info, nav)
        val identity = identify(info, user, uuid, firstMobile = true, reuse = false, fromQr = true, tokenSav = "")
        val u = if (identity.modeCompLog == 1) user.lowercase() else user
        val t = if (identity.modeCompMdp == 1) token.lowercase() else token
        val (finalInfo, authentication, _) = finish(base, info, u, identity, t, nav)
        if (hasSecurityModal(authentication)) {
            val tok = authentication["jetonConnexionAppliMobile"]!!.jsonPrimitive.content
            return loginToken(base, identity.login ?: user, tok, uuid, instance.navigatorIdentifier)
        }
        return finishLoginManually(base, finalInfo, instance, authentication, identity, user)
    }
}
