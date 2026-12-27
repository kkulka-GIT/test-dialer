package com.example.testdialer.active

import android.content.Context
import com.example.testdialer.data.DataVolume
import com.example.testdialer.domain.ScenarioStepDefinition
import com.example.testdialer.domain.StepId
import com.example.testdialer.domain.TestAction
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class SavedScenarioPlan(val id: String, val name: String, val scenario: LocalScenario)

/** Parameter-only plan storage. Loading a plan creates fresh step ids and never executes a service. */
class ScenarioPlanStore(context: Context) {
    private val preferences = context.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)

    fun list(): List<SavedScenarioPlan> = runCatching {
        val array = JSONArray(preferences.getString("items", "[]"))
        (0 until array.length()).mapNotNull { index -> runCatching { decode(array.getJSONObject(index)) }.getOrNull() }
    }.getOrDefault(emptyList())

    /** Prefill a distinct copy name without changing storage or the original plan. */
    fun suggestCopyName(sourceName: String): String {
        val existingNames = list().map { it.name.trim() }
        val base = sourceName.trim()
        for (number in 1..MAX_PLANS + 1) {
            val suffix = if (number == 1) " – kopia" else " – kopia $number"
            val prefix = base.take(80 - suffix.length)
                .dropLastWhile { Character.isHighSurrogate(it) }.trimEnd()
            val candidate = prefix + suffix
            if (existingNames.none { it.equals(candidate, ignoreCase = true) }) return candidate
        }
        error("Nie można zaproponować nazwy kopii.")
    }

    fun save(name: String, source: LocalScenario): Boolean = synchronized(preferences) {
        val items = list()
        require(items.size < MAX_PLANS) { "Zapisano już $MAX_PLANS planów. Usuń niepotrzebny plan." }
        val saved = SavedScenarioPlan(UUID.randomUUID().toString(), name.trim(), source)
        validate(saved)
        write(items + saved)
    }

    fun delete(id: String): Boolean = synchronized(preferences) { write(list().filterNot { it.id == id }) }

    fun previewImport(incoming: List<SavedScenarioPlan>): ScenarioPlanImportResult = merge(list(), incoming).second

    /** Validates and merges the complete archive before one durable write. Existing plans are never replaced. */
    fun importItems(incoming: List<SavedScenarioPlan>): ScenarioPlanImportResult = synchronized(preferences) {
        val (merged, result) = merge(list(), incoming)
        if (result.added > 0) check(write(merged)) { "Nie udało się zapisać importu." }
        result
    }

    fun instantiate(id: String): LocalScenario {
        val saved = requireNotNull(list().firstOrNull { it.id == id }) { "Plan jest niedostępny." }
        val amounts = mutableMapOf<StepId, Long?>()
        val steps = saved.scenario.steps.mapIndexed { index, old ->
            val fresh = StepId("plan-${UUID.randomUUID()}")
            if (saved.scenario.dataAmounts.containsKey(old.id)) amounts[fresh] = saved.scenario.dataAmounts[old.id]
            old.copy(id = fresh, order = index)
        }
        return LocalScenario("saved-plan-${UUID.randomUUID()}", saved.name, steps, amounts)
    }

    private fun write(items: List<SavedScenarioPlan>): Boolean {
        val array = JSONArray()
        items.forEach { plan ->
            val steps = JSONArray()
            plan.scenario.steps.forEach { step ->
                steps.put(JSONObject().put("title", step.title).put("instruction", step.instruction)
                    .put("type", step.action.serviceType.name).put("target", when (val action = step.action) {
                        is TestAction.Voice -> action.destination
                        is TestAction.Sms -> action.destination
                        is TestAction.Data -> action.target
                    }).apply {
                        (step.action as? TestAction.Sms)?.message?.let { put("message", it) }
                        if (plan.scenario.dataAmounts.containsKey(step.id)) {
                            put("requiresBytes", true)
                            plan.scenario.dataAmounts[step.id]?.let { put("bytes", it) }
                        }
                    })
            }
            array.put(JSONObject().put("id", plan.id).put("name", plan.name).put("steps", steps))
        }
        return preferences.edit().putString("items", array.toString()).commit()
    }

    private fun merge(before: List<SavedScenarioPlan>, incoming: List<SavedScenarioPlan>): Pair<List<SavedScenarioPlan>, ScenarioPlanImportResult> {
        require(incoming.size <= MAX_PLANS) { "Plik zawiera za dużo planów." }
        incoming.forEach(::validate)
        val additions = mutableListOf<SavedScenarioPlan>()
        incoming.forEach { candidate ->
            if ((before + additions).none { sameContent(it, candidate) }) additions += candidate.copy(id = UUID.randomUUID().toString())
        }
        require(before.size + additions.size <= MAX_PLANS) { "Brak miejsca. Maksymalnie $MAX_PLANS planów; usuń zbędne i ponów import." }
        return (before + additions) to ScenarioPlanImportResult(additions.size, incoming.size - additions.size)
    }

    private fun sameContent(a: SavedScenarioPlan, b: SavedScenarioPlan): Boolean =
        a.name == b.name && a.scenario.steps.map { it.title to (it.instruction to it.action) } ==
            b.scenario.steps.map { it.title to (it.instruction to it.action) } &&
            a.scenario.steps.map { a.scenario.dataAmounts[it.id] } == b.scenario.steps.map { b.scenario.dataAmounts[it.id] } &&
            a.scenario.steps.map { a.scenario.dataAmounts.containsKey(it.id) } == b.scenario.steps.map { b.scenario.dataAmounts.containsKey(it.id) }

    private fun decode(item: JSONObject): SavedScenarioPlan {
        val id = item.getString("id")
        val name = item.getString("name")
        val encoded = item.getJSONArray("steps")
        val amounts = mutableMapOf<StepId, Long?>()
        val steps = (0 until encoded.length()).map { index ->
            val raw = encoded.getJSONObject(index)
            val stepId = StepId("stored-$index")
            val target = raw.getString("target")
            val action = when (raw.getString("type")) {
                "VOICE" -> TestAction.Voice(target)
                "SMS" -> TestAction.Sms(target, if (raw.has("message")) raw.getString("message") else null)
                "DATA" -> TestAction.Data(target)
                else -> error("Nieznany rodzaj kroku")
            }
            if (raw.optBoolean("requiresBytes")) amounts[stepId] = if (raw.has("bytes")) raw.getLong("bytes") else null
            ScenarioStepDefinition(stepId, index, raw.getString("title"), raw.getString("instruction"), action)
        }
        return SavedScenarioPlan(id, name, LocalScenario("stored-$id", name, steps, amounts)).also(::validate)
    }

    private fun validate(plan: SavedScenarioPlan) {
        require(plan.id.isNotBlank() && plan.name.isNotBlank() && plan.name.length <= 80) { "Nazwa planu: od 1 do 80 znaków." }
        require(plan.scenario.steps.isNotEmpty() && plan.scenario.steps.size <= MAX_STEPS) { "Plan musi mieć od 1 do $MAX_STEPS kroków." }
        plan.scenario.steps.forEach { step ->
            require(step.title.length <= 120 && step.instruction.length <= 2_000)
            when (val action = step.action) {
                is TestAction.Voice -> require(action.destination.length <= 500)
                is TestAction.Sms -> require(action.destination.length <= 500 && (action.message?.length ?: 0) <= 10_000)
                is TestAction.Data -> require(action.target.length <= 2_000 && (plan.scenario.dataAmounts[step.id] == null || plan.scenario.dataAmounts[step.id] in 1..DataVolume.MAX_BYTES))
            }
        }
    }

    companion object {
        const val PREFERENCES = "scenario-plans-v1"
        const val MAX_PLANS = 20
        const val MAX_STEPS = 50
    }
}

data class ScenarioPlanImportResult(val added: Int, val skipped: Int)
