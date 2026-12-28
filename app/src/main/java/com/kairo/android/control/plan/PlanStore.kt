package com.kairo.android.control.plan

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Persists the active task plan and its completed step ids in private storage. */
class SharedPrefsPlanPersistence(context: Context) : PlanPersistence {
    private val prefs = context.applicationContext
        .getSharedPreferences("kairo_task_plan", Context.MODE_PRIVATE)

    override fun load(): PlanSnapshot? {
        val raw = prefs.getString(KEY, null) ?: return null
        return try {
            val root = JSONObject(raw)
            val p = root.optJSONObject("plan") ?: return null
            val steps = ArrayList<PlanStep>()
            val array = p.optJSONArray("steps") ?: JSONArray()
            for (i in 0 until array.length()) {
                val s = array.optJSONObject(i) ?: continue
                val deps = ArrayList<String>()
                val depArray = s.optJSONArray("depends_on") ?: JSONArray()
                for (j in 0 until depArray.length()) deps.add(depArray.optString(j, ""))
                steps.add(
                    PlanStep(
                        id = s.optString("id", ""),
                        order = s.optInt("order", i + 1),
                        action = s.optString("action", ""),
                        target = s.optString("target", ""),
                        message = s.optString("message", ""),
                        app = s.optString("app", ""),
                        repeat = s.optBoolean("repeat", false),
                        description = s.optString("description", ""),
                        dependsOn = deps,
                        requiresConfirmation = s.optBoolean("requires_confirmation", false),
                        maxAttempts = s.optInt("max_attempts", 1),
                        timeoutMs = s.optLong("timeout_ms", 15_000L),
                        state = PlanStepState.valueOf(
                            s.optString("state", PlanStepState.PENDING.name)
                        ),
                        attempts = s.optInt("attempts", 0),
                        error = s.optString("error", "")
                    )
                )
            }
            val plan = TaskPlan(
                id = p.optString("id", ""),
                request = p.optString("request", ""),
                steps = steps,
                state = PlanState.valueOf(p.optString("state", PlanState.RUNNING.name)),
                currentStepId = p.optString("current_step_id", ""),
                error = p.optString("error", ""),
                createdAt = p.optLong("created_at", 0L),
                updatedAt = p.optLong("updated_at", 0L)
            )
            val executed = ArrayList<String>()
            val execArray = root.optJSONArray("executed") ?: JSONArray()
            for (i in 0 until execArray.length()) executed.add(execArray.optString(i, ""))
            val resolved = HashMap<String, String>()
            val resolvedObject = root.optJSONObject("resolved") ?: JSONObject()
            for (key in resolvedObject.keys()) resolved[key] = resolvedObject.optString(key, "")
            PlanSnapshot(plan, executed, resolved)
        } catch (e: Exception) {
            null
        }
    }

    override fun save(snapshot: PlanSnapshot) {
        val plan = snapshot.plan
        val steps = JSONArray()
        for (s in plan.steps) {
            steps.put(JSONObject().apply {
                put("id", s.id)
                put("order", s.order)
                put("action", s.action)
                put("target", s.target)
                put("message", s.message)
                put("app", s.app)
                put("repeat", s.repeat)
                put("description", s.description)
                put("depends_on", JSONArray(s.dependsOn))
                put("requires_confirmation", s.requiresConfirmation)
                put("max_attempts", s.maxAttempts)
                put("timeout_ms", s.timeoutMs)
                put("state", s.state.name)
                put("attempts", s.attempts)
                put("error", s.error)
            })
        }
        val resolved = JSONObject()
        for ((key, value) in snapshot.resolved) resolved.put(key, value)
        val root = JSONObject().apply {
            put("plan", JSONObject().apply {
                put("id", plan.id)
                put("request", plan.request)
                put("steps", steps)
                put("state", plan.state.name)
                put("current_step_id", plan.currentStepId)
                put("error", plan.error)
                put("created_at", plan.createdAt)
                put("updated_at", plan.updatedAt)
            })
            put("executed", JSONArray(snapshot.executedStepIds))
            put("resolved", resolved)
        }
        prefs.edit().putString(KEY, root.toString()).apply()
    }

    override fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private companion object {
        const val KEY = "plan"
    }
}
