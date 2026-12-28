package com.kairo.android.control

import android.content.Context
import org.json.JSONObject

/**
 * Persists only the pending action state and its identifiers. Message bodies
 * are stored because the confirmed action needs them after a process restart;
 * the file stays inside the app's private storage.
 */
class SharedPrefsActionPersistence(context: Context) : ActionPersistence {
    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    override fun load(): PersistedActionState? {
        val raw = prefs.getString(KEY, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val pendingObject = root.optJSONObject("pending")
            val pending = if (pendingObject == null) null else PendingAction(
                action = pendingObject.optString("action", ""),
                target = pendingObject.optString("target", ""),
                message = pendingObject.optString("message", ""),
                repeat = pendingObject.optBoolean("repeat", false),
                fromVoice = pendingObject.optBoolean("from_voice", false),
                simSubscriptionId = if (pendingObject.has("sim_subscription_id")) {
                    pendingObject.optInt("sim_subscription_id")
                } else {
                    null
                },
                simLabel = pendingObject.optString("sim_label", ""),
                app = pendingObject.optString("app", ""),
                id = pendingObject.optString("id", "")
            )
            PersistedActionState(
                state = root.optString("state", ActionState.IDLE.name),
                pending = pending,
                expiresAtMs = root.optLong("expires_at_ms", 0L),
                outcomeAtMs = root.optLong("outcome_at_ms", 0L)
            )
        } catch (e: Exception) {
            null
        }
    }

    override fun save(snapshot: PersistedActionState) {
        val root = JSONObject().apply {
            put("state", snapshot.state)
            put("expires_at_ms", snapshot.expiresAtMs)
            put("outcome_at_ms", snapshot.outcomeAtMs)
            snapshot.pending?.let { p ->
                put("pending", JSONObject().apply {
                    put("action", p.action)
                    put("target", p.target)
                    put("message", p.message)
                    put("repeat", p.repeat)
                    put("from_voice", p.fromVoice)
                    if (p.simSubscriptionId != null) {
                        put("sim_subscription_id", p.simSubscriptionId)
                    }
                    put("sim_label", p.simLabel)
                    put("app", p.app)
                    put("id", p.id)
                })
            }
        }
        prefs.edit().putString(KEY, root.toString()).commit()
    }

    override fun clear() {
        prefs.edit().remove(KEY).commit()
    }

    companion object {
        private const val PREFS = "kairo_action_state"
        private const val KEY = "state"
    }
}
