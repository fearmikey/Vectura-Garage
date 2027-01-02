package com.fearmikey.garage.data.sync

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest

/** An HTTP error from Garage Server; [code] 401/403 means the app password was rejected. */
class SyncHttpException(val code: Int, message: String) : IOException(message)

/**
 * A successful (2xx) answer that isn't the sync API's JSON: the address leads to something else, such as
 * a sign-in page ([webPage]). [redirectedTo] is where the request ended up when it was redirected
 * (no credentials or query).
 */
class NotSyncApiException(val webPage: Boolean, val redirectedTo: String?) : IOException(
    buildString {
        append(if (webPage) "This address opened a web page" else "This address didn't answer like Vectura Garage Server")
        if (redirectedTo != null) append(" (redirected to $redirectedTo)")
        append(". Enter only the server's address, like http://192.168.1.10:8080.")
        if (webPage) append(" If a reverse proxy asks for a sign-in first, let /api/sync/ through without it.")
    },
)

/** The server's mass-delete guard refused a push (HTTP 409 `mass_delete`); nothing in that batch was applied. */
class MassDeleteRefusedException(val deletes: Int) : IOException("Server refused $deletes deletions until they are confirmed")

data class ServerInfo(
    val apiVersion: Int,
    val minApiVersion: Int,
    val serverVersion: String,
    val serverTime: Long,
    val empty: Boolean,
    /** Optional capabilities added within v1 (e.g. "appearance"); older servers send none. */
    val features: Set<String> = emptySet(),
    /** The app password also reaches this person's household garages (feature "garages"). */
    val allGarages: Boolean = false,
    /** The garage this answer is about (feature "garages"); null from an older server. */
    val garageId: Long? = null,
)

/** One of the garages an app password for all garages can sync; [main] is the one it is bound to. */
data class RemoteGarage(val id: Long, val name: String, val role: String, val main: Boolean, val currency: String)

data class PushResult(val entity: String, val uuid: String, val accepted: Boolean, val record: RemoteRecord)

data class ChangesPage(val records: List<RemoteRecord>, val next: Long, val more: Boolean)

/** The server's merged settings after a PUT, plus the keys it didn't know ([ignored]) or refused ([rejected]). */
data class SettingsResponse(
    val settings: Map<String, SettingsSync.Entry>,
    val ignored: Set<String> = emptySet(),
    val rejected: Set<String> = emptySet(),
)

data class ConflictEntry(
    val id: Long,
    val at: Long,
    val entity: String,
    val title: String,
    val winnerDevice: String,
    val loserDevice: String,
    val winnerDeleted: Boolean,
    val loserDeleted: Boolean,
    val changes: List<Triple<String, String, String>>,
)

/** Client for Garage Server's `/api/sync/v1` (raw OkHttp + Gson, like WebDavBackupRepository). */
class GarageSyncApi(
    private val baseClient: OkHttpClient,
    private val serverUrl: String,
    private val username: String,
    private val password: String,
    private val deviceId: String,
    private val schemaVersion: Int,
    private val appVersion: String,
    /** Names a household garage in every request; null = the garage the app password is bound to. */
    private val garageId: Long? = null,
) {
    private val base = serverUrl.trim().trimEnd('/') + "/api/sync/v1"
    private val client = baseClient.newBuilder()
        .readTimeout(java.time.Duration.ofSeconds(60))
        .writeTimeout(java.time.Duration.ofSeconds(120))
        .build()

    /** The same server and sign-in for a household, so a sync that is running never mixes two servers. */
    fun forGarage(id: Long) = GarageSyncApi(baseClient, serverUrl, username, password, deviceId, schemaVersion, appVersion, id)

    private fun request(path: String) = Request.Builder()
        .url(base + path)
        .header("Authorization", Credentials.basic(username, password, Charsets.UTF_8))
        .header("X-Garage-Device", deviceId)
        .header("X-Garage-Schema", schemaVersion.toString())
        .header("X-Garage-App", appVersion)
        .apply { garageId?.let { header("X-Garage-Id", it.toString()) } }

    private fun call(req: Request): String = call(req) { _, body -> body }

    private fun <T> call(req: Request, read: (Response, String) -> T): T = client.newCall(req).execute().use { r ->
        val body = r.body.string()
        if (r.code == 409) massDeleteRefusal(body)?.let { throw it }
        if (!r.isSuccessful) throw SyncHttpException(r.code, body.take(200).ifBlank { "HTTP ${r.code}" })
        read(r, body)
    }

    private fun json(req: Request): JsonObject = call(req) { r, body ->
        val parsed = try { JsonParser.parseString(body) } catch (_: JsonParseException) { null }
        parsed as? JsonObject ?: throw NotSyncApiException(
            webPage = r.body.contentType()?.subtype == "html" || body.trimStart().startsWith("<"),
            redirectedTo = r.request.url.takeIf { it != req.url }
                ?.newBuilder()?.username("")?.password("")?.query(null)?.fragment(null)?.build()?.toString(),
        )
    }

    fun info(): ServerInfo {
        val o = json(request("/info").get().build())
        return ServerInfo(
            o.get("apiVersion").asInt, o.get("minApiVersion").asInt, o.get("serverVersion")?.asString.orEmpty(),
            o.get("serverTime").asLong, o.get("empty")?.asBoolean ?: false,
            o.get("features")?.takeIf { it.isJsonArray }?.asJsonArray?.mapNotNull { f -> f.takeIf { it.isJsonPrimitive }?.asString }?.toSet().orEmpty(),
            allGarages = o.get("scope")?.takeIf { it.isJsonPrimitive }?.asString == "all",
            garageId = o.get("garageId")?.takeIf { it.isJsonPrimitive }?.asLong,
        )
    }

    /** The garages this app password can sync; needs the "garages" feature and [ServerInfo.allGarages]. */
    fun garages(): List<RemoteGarage> = json(request("/garages").get().build()).getAsJsonArray("garages").map { el ->
        val g = el.asJsonObject
        RemoteGarage(g.get("id").asLong, g.get("name").asString, g.get("role").asString, g.get("main").asBoolean, g.get("currency")?.asString.orEmpty())
    }

    fun push(
        batchId: String,
        deviceName: String,
        records: List<OutgoingRecord>,
        confirmDeletes: Boolean = false,
    ): List<PushResult> {
        val body = JsonObject().apply {
            addProperty("batchId", batchId)
            addProperty("deviceName", deviceName)
            // The user confirmed a mass delete in the app: tell the server's guard (API v1 additive field).
            if (confirmDeletes) addProperty("confirmDeletes", true)
            add("records", JsonArray().apply {
                for (r in records) add(JsonObject().apply {
                    addProperty("entity", r.entity)
                    addProperty("uuid", r.uuid)
                    addProperty("updatedAt", r.updatedAt)
                    if (r.deletedAt != null) addProperty("deletedAt", r.deletedAt)
                    addProperty("base", r.base)
                    add("fields", r.fields)
                })
            })
        }
        val o = json(request("/push").post(body.toString().toRequestBody(JSON)).build())
        return o.getAsJsonArray("results").map { el ->
            val x = el.asJsonObject
            PushResult(x.get("entity").asString, x.get("uuid").asString, x.get("status").asString == "accepted", remote(x.getAsJsonObject("record")))
        }
    }

    /** [deviceName] names this phone in a garage it may only read (it never pushes there). */
    fun changes(since: Long, limit: Int = 500, deviceName: String? = null): ChangesPage {
        val name = deviceName?.let { "&deviceName=" + java.net.URLEncoder.encode(it, "UTF-8") }.orEmpty()
        val o = json(request("/changes?since=$since&limit=$limit$name").get().build())
        return ChangesPage(o.getAsJsonArray("records").map { remote(it.asJsonObject) }, o.get("next").asLong, o.get("more").asBoolean)
    }

    fun conflicts(limit: Int = 100): List<ConflictEntry> =
        json(request("/conflicts?limit=$limit").get().build()).getAsJsonArray("conflicts").map { el ->
            val c = el.asJsonObject
            ConflictEntry(
                c.get("id").asLong, c.get("at").asLong, c.get("entity").asString, c.get("title")?.asString.orEmpty(),
                c.get("winnerDevice").asString, c.get("loserDevice").asString,
                c.get("winnerDeleted")?.asBoolean ?: false, c.get("loserDeleted")?.asBoolean ?: false,
                c.getAsJsonArray("changes").map { d ->
                    val x = d.asJsonObject
                    Triple(x.get("field").asString, x.get("overwritten").asString, x.get("kept").asString)
                },
            )
        }

    /** Sends the app's colors (appearance.json) so the server's web pages can match; needs the "appearance" feature. */
    fun putAppearance(json: String) {
        call(request("/appearance").put(json.toRequestBody(JSON)).build())
    }

    /** Last-writer-wins upload of the shared settings ([SettingsSync]); needs the "settings" feature. */
    fun putSettings(settings: Map<String, SettingsSync.Entry>): SettingsResponse =
        parseSettings(call(request("/settings").put(settingsBody(settings).toRequestBody(JSON)).build()))

    /** Names (of [files]: name to SHA-256) the server doesn't have yet. */
    fun missingFiles(files: Map<String, String>): Set<String> {
        if (files.isEmpty()) return emptySet()
        val body = JsonObject().apply {
            add("files", JsonArray().apply {
                for ((name, sha) in files) add(JsonObject().apply { addProperty("name", name); addProperty("sha256", sha) })
            })
        }
        return json(request("/files/missing").post(body.toString().toRequestBody(JSON)).build())
            .getAsJsonArray("missing").map { it.asString }.toSet()
    }

    fun upload(name: String, sha256: String, file: File) {
        call(request("/files/$name").header("X-Content-SHA256", sha256).put(file.asRequestBody(OCTET)).build())
    }

    /** Downloads into [target] (via a temp file), verifying the server's SHA-256. */
    fun download(name: String, target: File) {
        client.newCall(request("/files/$name").get().build()).execute().use { r ->
            if (!r.isSuccessful) throw SyncHttpException(r.code, "HTTP ${r.code}")
            val expected = r.header("X-Content-SHA256")
            val tmp = File(target.parentFile, ".${target.name}.part")
            tmp.outputStream().use { out -> r.body.byteStream().copyTo(out) }
            if (expected != null && sha256(tmp) != expected) {
                tmp.delete()
                throw IOException("Downloaded $name doesn't match its checksum")
            }
            if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
        }
    }

    private fun remote(o: JsonObject) = RemoteRecord(
        o.get("entity").asString,
        o.get("uuid").asString,
        o.get("updatedAt").asLong,
        o.get("deletedAt")?.takeIf { !it.isJsonNull }?.asLong,
        o.getAsJsonObject("fields") ?: JsonObject(),
    )

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        private val OCTET = "application/octet-stream".toMediaType()

        /** Parses a 409 body; returns the refusal when it is the server's mass-delete guard, else null. */
        fun massDeleteRefusal(body: String): MassDeleteRefusedException? = runCatching {
            val o = JsonParser.parseString(body).asJsonObject
            if (o.get("error")?.asString != "mass_delete") return@runCatching null
            MassDeleteRefusedException(o.get("deletes")?.asInt ?: 0)
        }.getOrNull()

        /** `{"settings": {"<key>": {"value": "...", "updatedAt": ms}}}` */
        fun settingsBody(settings: Map<String, SettingsSync.Entry>): String = JsonObject().apply {
            add("settings", JsonObject().apply {
                for ((key, e) in settings) add(key, JsonObject().apply { addProperty("value", e.value); addProperty("updatedAt", e.updatedAt) })
            })
        }.toString()

        /** The GET/PUT answer; entries without a primitive value or a numeric updatedAt are dropped. */
        fun parseSettings(body: String): SettingsResponse {
            val o = JsonParser.parseString(body).asJsonObject
            val settings = LinkedHashMap<String, SettingsSync.Entry>()
            o.get("settings")?.takeIf { it.isJsonObject }?.asJsonObject?.entrySet()?.forEach { (key, el) ->
                val x = el.takeIf { it.isJsonObject }?.asJsonObject ?: return@forEach
                val value = x.get("value")?.takeIf { it.isJsonPrimitive }?.asString ?: return@forEach
                val at = x.get("updatedAt")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }?.asLong ?: return@forEach
                settings[key] = SettingsSync.Entry(value, at)
            }
            fun names(field: String) = o.get(field)?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { it.takeIf { e -> e.isJsonPrimitive }?.asString }?.toSet().orEmpty()
            return SettingsResponse(settings, names("ignored"), names("rejected"))
        }

        fun sha256(f: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            f.inputStream().use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    md.update(buf, 0, n)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}
