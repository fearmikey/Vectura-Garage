package com.fearmikey.garage.ui.maintenance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.repository.MaintenanceRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

/**
 * The service sheet's "Shop / garage" field (discussion #131): cleaning what was typed and picking
 * suggestions from shop names used before, on any vehicle. Pure, so JVM tests cover it.
 */
object ShopNames {
    /** How many suggestions the field shows at once. */
    const val MAX_SUGGESTIONS = 5

    private val SPACES = Regex("\\s+")

    /** [raw] trimmed, with runs of spaces (phone keyboards add them) made one. */
    fun clean(raw: String): String = raw.trim().replace(SPACES, " ")

    /**
     * The name to store for [raw]: the spelling already used for the same shop when there is one
     * ("joe's garage" saves as "Joe's Garage"), so one shop doesn't end up under several names.
     */
    fun canonical(raw: String, known: List<String>): String {
        val name = clean(raw)
        if (name.isEmpty()) return ""
        return known.firstOrNull { clean(it).equals(name, ignoreCase = true) }?.let(::clean) ?: name
    }

    /**
     * Suggestions for what has been typed so far: [known] is most recent first. Blank input lists
     * the most recent shops; otherwise names starting with the text come first, then names
     * containing it. The name already typed in full isn't suggested again.
     */
    fun suggestions(known: List<String>, typed: String, limit: Int = MAX_SUGGESTIONS): List<String> {
        val names = known.map(::clean).filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        val needle = clean(typed)
        if (needle.isEmpty()) return names.take(limit)
        val matches = names.filter { it.contains(needle, ignoreCase = true) && !it.equals(needle, ignoreCase = true) }
        val (prefix, inside) = matches.partition { it.startsWith(needle, ignoreCase = true) }
        return (prefix + inside).take(limit)
    }
}

/**
 * What "Save and add another" carries into the next form (discussion #131): one visit, several jobs.
 * Category, task, description, cost, notes and files start empty again, so each job is its own
 * record and the schedule and stats stay right.
 */
data class VisitPrefill(
    val date: Long,
    /** Canonical miles; 0 = unknown (the next form leaves Mileage blank too). */
    val mileage: Double,
    val shop: String,
)

/** The [VisitPrefill] for the job logged after this one at the same visit. */
fun MaintenanceRecord.nextJobPrefill(): VisitPrefill = VisitPrefill(date = date, mileage = mileage, shop = shop)

/** Shop names used before, for the service sheet's suggestions. */
@HiltViewModel
class ShopSuggestionsViewModel @Inject constructor(
    repository: MaintenanceRepository,
) : ViewModel() {
    val shops: StateFlow<List<String>> = repository.getShopNames()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}
