package com.kairo.android.memory

import com.kairo.android.security.ExecutionLimits
import com.kairo.android.security.SensitiveDataGuard
import org.json.JSONArray
import org.json.JSONObject

data class FavoriteContact(
    val name: String,
    val number: String
)

/** Non-secret preferences KAIRO remembers between sessions. */
data class MemorySnapshot(
    val voiceRate: Float = 1.0f,
    val favoriteApps: List<String> = emptyList(),
    val favoriteContacts: List<FavoriteContact> = emptyList(),
    val communicationPreference: String = "sms",
    val preferredSimId: Int? = null,
    val authorizedRoutines: List<String> = emptyList(),
    val taskContext: Map<String, String> = emptyMap(),
    val enabled: Boolean = true
)

interface MemoryBackend {
    fun loadRaw(): String?
    fun saveRaw(raw: String)
    fun clear()
}

/**
 * Persistent smart memory. Pure logic; Android encrypts the raw JSON with a
 * Keystore key. It refuses secrets (passwords, PINs, OTPs, card data) and can
 * be disabled, cleared, exported and restored.
 */
class KairoMemory(
    private val backend: MemoryBackend,
    private val now: () -> Long = { System.currentTimeMillis() }
) {
    private var snapshot: MemorySnapshot = loadSnapshot()

    private fun loadSnapshot(): MemorySnapshot {
        val raw = backend.loadRaw() ?: return MemorySnapshot()
        return try {
            fromJson(JSONObject(raw))
        } catch (e: Exception) {
            MemorySnapshot()
        }
    }

    fun snapshot(): MemorySnapshot = snapshot

    fun isEnabled(): Boolean = snapshot.enabled

    fun setEnabled(enabled: Boolean): MemorySnapshot {
        snapshot = snapshot.copy(enabled = enabled)
        persist()
        return snapshot
    }

    fun setVoiceRate(rate: Float): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        if (rate !in 0.5f..2.0f) return Result.failure(Exception("velocidade de voz invalida"))
        snapshot = snapshot.copy(voiceRate = rate)
        persist()
        return Result.success(snapshot)
    }

    fun setPreferredSim(subscriptionId: Int?): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        snapshot = snapshot.copy(preferredSimId = subscriptionId)
        persist()
        return Result.success(snapshot)
    }

    fun addFavoriteApp(app: String): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        val clean = app.trim()
        if (clean.isEmpty() || clean.length > 60) return Result.failure(Exception("aplicacao invalida"))
        if (SensitiveDataGuard.looksSensitive(clean)) {
            return Result.failure(Exception("nao guardo dados sensiveis na memoria"))
        }
        val apps = snapshot.favoriteApps.filterNot { it.equals(clean, ignoreCase = true) }
        val updated = (apps + clean).takeLast(ExecutionLimits.MAX_MEMORY_APPS)
        snapshot = snapshot.copy(favoriteApps = updated)
        persist()
        return Result.success(snapshot)
    }

    fun addFavoriteContact(name: String, number: String): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        val cleanName = name.trim()
        val cleanNumber = number.replace(Regex("[^0-9+]"), "")
        if (cleanName.isEmpty() || cleanName.length > 80) {
            return Result.failure(Exception("nome do contacto invalido"))
        }
        if (cleanNumber.length < 3) return Result.failure(Exception("numero do contacto invalido"))
        if (SensitiveDataGuard.looksSensitive(cleanName)) {
            return Result.failure(Exception("nao guardo dados sensiveis na memoria"))
        }
        val contacts = snapshot.favoriteContacts.filterNot {
            it.name.equals(cleanName, ignoreCase = true) || it.number == cleanNumber
        }
        val updated = (contacts + FavoriteContact(cleanName, cleanNumber))
            .takeLast(ExecutionLimits.MAX_MEMORY_CONTACTS)
        snapshot = snapshot.copy(favoriteContacts = updated)
        persist()
        return Result.success(snapshot)
    }

    fun setCommunicationPreference(value: String): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        val clean = value.trim().lowercase()
        if (clean !in setOf("sms", "whatsapp", "chamada")) {
            return Result.failure(Exception("preferencia de comunicacao invalida"))
        }
        snapshot = snapshot.copy(communicationPreference = clean)
        persist()
        return Result.success(snapshot)
    }

    fun authorizeRoutine(routineId: String): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        val clean = routineId.trim()
        if (clean.isEmpty()) return Result.failure(Exception("rotina invalida"))
        if (clean in snapshot.authorizedRoutines) return Result.success(snapshot)
        snapshot = snapshot.copy(authorizedRoutines = snapshot.authorizedRoutines + clean)
        persist()
        return Result.success(snapshot)
    }

    fun setTaskContext(key: String, value: String): Result<MemorySnapshot> {
        if (!snapshot.enabled) return Result.failure(Exception("a memoria esta desativada"))
        val cleanKey = key.trim().take(60)
        val cleanValue = value.trim().take(300)
        if (cleanKey.isEmpty()) return Result.failure(Exception("chave invalida"))
        if (SensitiveDataGuard.looksSensitive(cleanValue) || SensitiveDataGuard.looksSensitive(cleanKey)) {
            return Result.failure(Exception("nao guardo dados sensiveis na memoria"))
        }
        val context = LinkedHashMap(snapshot.taskContext)
        if (cleanValue.isEmpty()) context.remove(cleanKey) else context[cleanKey] = cleanValue
        snapshot = snapshot.copy(taskContext = context)
        persist()
        return Result.success(snapshot)
    }

    fun deleteContact(name: String): MemorySnapshot {
        snapshot = snapshot.copy(
            favoriteContacts = snapshot.favoriteContacts.filterNot {
                it.name.equals(name.trim(), ignoreCase = true)
            }
        )
        persist()
        return snapshot
    }

    fun clear(): MemorySnapshot {
        snapshot = MemorySnapshot(enabled = snapshot.enabled)
        backend.clear()
        persist()
        return snapshot
    }

    /** Export configuration as JSON. Never includes passwords or tokens. */
    fun exportJson(): String = toJson(snapshot).toString()

    /** Replace memory with validated JSON. Invalid JSON leaves memory unchanged. */
    fun importJson(raw: String): Result<MemorySnapshot> {
        return try {
            val imported = fromJson(JSONObject(raw.trim()))
            snapshot = imported
            persist()
            Result.success(snapshot)
        } catch (e: Exception) {
            Result.failure(Exception("configuracao invalida"))
        }
    }

    private fun persist() {
        if (snapshot.enabled) {
            backend.saveRaw(toJson(snapshot).toString())
        } else if (backend.loadRaw() == null) {
            backend.saveRaw(toJson(snapshot).toString())
        }
    }

    private fun toJson(value: MemorySnapshot): JSONObject = JSONObject().apply {
        put("version", 1)
        put("enabled", value.enabled)
        put("voice_rate", value.voiceRate.toDouble())
        put("communication_preference", value.communicationPreference)
        value.preferredSimId?.let { put("preferred_sim_id", it) }
        put("favorite_apps", JSONArray(value.favoriteApps))
        put("favorite_contacts", JSONArray().apply {
            for (contact in value.favoriteContacts) {
                put(JSONObject().apply {
                    put("name", contact.name)
                    put("number", contact.number)
                })
            }
        })
        put("authorized_routines", JSONArray(value.authorizedRoutines))
        put("task_context", JSONObject(value.taskContext))
        put("updated_at", now())
    }

    private fun fromJson(json: JSONObject): MemorySnapshot {
        val enabled = json.optBoolean("enabled", true)
        val rate = json.optDouble("voice_rate", 1.0).toFloat().coerceIn(0.5f, 2.0f)
        val comm = json.optString("communication_preference", "sms").lowercase()
            .takeIf { it in setOf("sms", "whatsapp", "chamada") } ?: "sms"
        val preferredSim = if (json.has("preferred_sim_id")) json.optInt("preferred_sim_id") else null
        val apps = ArrayList<String>()
        val appArray = json.optJSONArray("favorite_apps") ?: JSONArray()
        for (i in 0 until appArray.length()) {
            val app = appArray.optString(i, "").trim()
            if (app.isNotEmpty() && app.length <= 60 && !SensitiveDataGuard.looksSensitive(app)) {
                apps.add(app)
            }
        }
        val contacts = ArrayList<FavoriteContact>()
        val contactArray = json.optJSONArray("favorite_contacts") ?: JSONArray()
        for (i in 0 until contactArray.length()) {
            val obj = contactArray.optJSONObject(i) ?: continue
            val name = obj.optString("name", "").trim()
            val number = obj.optString("number", "").replace(Regex("[^0-9+]"), "")
            if (name.isNotEmpty() && name.length <= 80 && number.length >= 3 &&
                !SensitiveDataGuard.looksSensitive(name)
            ) {
                contacts.add(FavoriteContact(name, number))
            }
        }
        val routines = ArrayList<String>()
        val routineArray = json.optJSONArray("authorized_routines") ?: JSONArray()
        for (i in 0 until routineArray.length()) {
            val id = routineArray.optString(i, "").trim()
            if (id.isNotEmpty()) routines.add(id)
        }
        val taskContext = LinkedHashMap<String, String>()
        val contextObject = json.optJSONObject("task_context") ?: JSONObject()
        for (key in contextObject.keys()) {
            val value = contextObject.optString(key, "").trim()
            if (value.isNotEmpty() && !SensitiveDataGuard.looksSensitive(value)) {
                taskContext[key.take(60)] = value.take(300)
            }
        }
        return MemorySnapshot(
            voiceRate = rate,
            favoriteApps = apps.takeLast(ExecutionLimits.MAX_MEMORY_APPS),
            favoriteContacts = contacts.takeLast(ExecutionLimits.MAX_MEMORY_CONTACTS),
            communicationPreference = comm,
            preferredSimId = preferredSim,
            authorizedRoutines = routines,
            taskContext = taskContext,
            enabled = enabled
        )
    }
}

class InMemoryBackend(private var raw: String? = null) : MemoryBackend {
    override fun loadRaw(): String? = raw
    override fun saveRaw(raw: String) {
        this.raw = raw
    }
    override fun clear() {
        raw = null
    }
}
