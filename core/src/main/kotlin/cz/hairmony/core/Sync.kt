package cz.hairmony.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import java.security.MessageDigest

/** Co záznam je (termín, klientka…) a jeho stálé označení, stejné ve všech telefonech. */
data class SyncKey(val kind: String, val uid: String) : Comparable<SyncKey> {
    override fun compareTo(other: SyncKey) = compareValuesBy(this, other, { it.kind }, { it.uid })
}

/** Kdy a ve kterém telefonu záznam vznikl nebo se naposledy změnil. Novější verze vyhrává. */
data class SyncVersion(val at: Long, val by: String) : Comparable<SyncVersion> {
    override fun compareTo(other: SyncVersion) = compareValuesBy(this, other, { it.at }, { it.by })
}

/** Záznam s verzí. [body] null = smazaný (zapamatuje se, aby ho druhý telefon nevrátil zpět). */
data class SyncRecord(val version: SyncVersion, val body: JsonObject?)

/** Co telefon o záznamu ví od minulé synchronizace. [hash] null = smazaný. */
data class SyncMark(val version: SyncVersion, val hash: String?)

/** Celý stav jednoho telefonu, jak se ukládá do zálohy. */
data class SyncSnapshot(
    val device: String,
    val deviceName: String,
    val savedAt: Long,
    val records: Map<SyncKey, SyncRecord>,
) {
    fun live(kind: String): Int = records.count { it.key.kind == kind && it.value.body != null }
}

class NewerSyncFormatException : IllegalStateException("Data uložila novější verze aplikace. Aktualizujte aplikaci v tomto telefonu.")

/**
 * Synchronizace mezi telefony. Každý telefon ukládá jen svůj vlastní soubor s celým stavem a čte soubory
 * ostatních, takže si je nikdy nepřepíšou. U každého záznamu platí poslední změna.
 */
object SyncEngine {
    /** Verze záznamů při prvním připojení telefonu k už existujícím datům: cokoliv z nich má přednost. */
    const val BASELINE = 1L

    fun hash(body: JsonObject): String = hash(canonical(body).toString())

    fun hash(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
            .take(12).joinToString("") { "%02x".format(it) }

    /** Pořadí klíčů nesmí hrát roli. */
    private fun canonical(e: JsonElement): JsonElement = when (e) {
        is JsonObject -> JsonObject(e.toSortedMap().mapValuesTo(LinkedHashMap()) { canonical(it.value) })
        is JsonArray -> JsonArray(e.map(::canonical))
        else -> e
    }

    /**
     * Porovná data v telefonu ([local]) s tím, co věděl při minulé synchronizaci ([known]), a dá změněným,
     * novým a smazaným záznamům novou verzi. [baseline] = první připojení k existujícím datům.
     */
    fun detect(
        local: Map<SyncKey, JsonObject>,
        known: Map<SyncKey, SyncMark>,
        now: Long,
        me: String,
        baseline: Boolean = false,
    ): Map<SyncKey, SyncRecord> {
        // I s hodinami pozadu musí změna záznamu, který telefon už viděl, dostat vyšší verzi.
        fun next(old: SyncMark?) = SyncVersion(if (baseline) BASELINE else maxOf(now, (old?.version?.at ?: 0) + 1), me)
        val out = HashMap<SyncKey, SyncRecord>()
        local.forEach { (key, body) ->
            val old = known[key]
            out[key] = SyncRecord(if (old != null && old.hash == hash(body)) old.version else next(old), body)
        }
        known.forEach { (key, old) ->
            if (key !in local) out[key] = SyncRecord(if (old.hash == null) old.version else next(old), null)
        }
        return out
    }

    /** Záznamy z ostatních telefonů, které jsou novější než moje (ze všech telefonů ten nejnovější). */
    fun incoming(mine: Map<SyncKey, SyncRecord>, others: Collection<Map<SyncKey, SyncRecord>>): Map<SyncKey, SyncRecord> {
        val out = HashMap<SyncKey, SyncRecord>()
        others.forEach { records ->
            records.forEach { (key, r) ->
                val best = out[key] ?: mine[key]
                if (best == null || r.version > best.version) out[key] = r
            }
        }
        return out
    }
}

/** Zápis stavu telefonu do souboru (JSON). */
object SyncFile {
    const val FORMAT = "hairmony-synchronizace"
    private const val VERSION = 1L

    fun matches(text: String): Boolean = text.take(200).contains("\"$FORMAT\"")

    fun encode(s: SyncSnapshot): String = buildJsonObject {
        put("format", FORMAT)
        put("verze", VERSION)
        put("telefon", s.device)
        put("nazevTelefonu", s.deviceName)
        put("ulozeno", s.savedAt)
        put(
            "zaznamy",
            buildJsonArray {
                s.records.toSortedMap().forEach { (key, r) ->
                    add(
                        buildJsonObject {
                            put("druh", key.kind)
                            put("id", key.uid)
                            put("zmeneno", r.version.at)
                            put("kdo", r.version.by)
                            put("data", r.body ?: JsonNull)
                        },
                    )
                }
            },
        )
    }.toString()

    fun decode(text: String): SyncSnapshot {
        val root = Json.parseToJsonElement(text).jsonObject
        require(root["format"]?.jsonPrimitive?.contentOrNull == FORMAT) { "Soubor není záloha Hairmony" }
        if (root.getValue("verze").jsonPrimitive.long > VERSION) throw NewerSyncFormatException()
        return SyncSnapshot(
            device = root.getValue("telefon").jsonPrimitive.content,
            deviceName = root["nazevTelefonu"]?.jsonPrimitive?.contentOrNull.orEmpty(),
            savedAt = root["ulozeno"]?.jsonPrimitive?.long ?: 0,
            records = root.getValue("zaznamy").jsonArray.associate { el ->
                val o = el.jsonObject
                SyncKey(o.getValue("druh").jsonPrimitive.content, o.getValue("id").jsonPrimitive.content) to SyncRecord(
                    SyncVersion(o.getValue("zmeneno").jsonPrimitive.long, o.getValue("kdo").jsonPrimitive.content),
                    o["data"] as? JsonObject,
                )
            },
        )
    }
}
