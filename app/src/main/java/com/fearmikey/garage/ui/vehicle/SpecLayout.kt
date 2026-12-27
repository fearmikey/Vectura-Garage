package com.fearmikey.garage.ui.vehicle

import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.CustomSpecGroup

/** The custom rows of one group: those without a subgroup first (null), then each subgroup. Never empty. */
data class SpecSection<T>(val group: String, val blocks: List<SpecBlock<T>>)

data class SpecBlock<T>(val subgroup: String?, val rows: List<T>)

/**
 * The one place that decides the order of spec groups, subgroups and rows (issue #168), shared by the Specs
 * tab, the editor and the Service history report.
 */
object SpecLayout {

    /** Section of the standard manufacturing fields. Not a [CustomSpecGroup]: no custom row can be in it. */
    const val MANUFACTURING = "manufacturing"

    /**
     * Every group in display order: the fixed ones, then the user's own among [present] in the order they
     * first appear, then "Other specs".
     */
    fun groupOrder(present: List<String>): List<String> =
        CustomSpecGroup.all - CustomSpecGroup.OTHER + MANUFACTURING +
            present.filter { CustomSpecGroup.customName(it) != null }.distinct() + CustomSpecGroup.OTHER

    /** [rows] by group and subgroup, in display order; rows keep their list order. Empty groups are left out. */
    fun <T> sections(rows: List<T>, groupOf: (T) -> String, subgroupOf: (T) -> String?): List<SpecSection<T>> {
        val byGroup = rows.groupBy(groupOf)
        return groupOrder(rows.map(groupOf)).mapNotNull { group ->
            byGroup[group]?.let { inGroup ->
                SpecSection(
                    group,
                    inGroup.groupBy { subgroupOf(it)?.trim()?.ifEmpty { null } }
                        .map { (subgroup, block) -> SpecBlock(subgroup, block) }
                        .sortedBy { it.subgroup != null },
                )
            }
        }
    }
}

/**
 * A custom row while the editor is open. [id] is stable for the session. [group] is the section it is shown in,
 * worked out once when the editor opens, so typing a name never makes a row jump to another group.
 */
data class SpecRow(val id: Long, val spec: CustomSpec, val group: String) {
    val subgroup: String? get() = spec.subgroup?.trim()?.ifEmpty { null }
}

/**
 * Edits of the Specs editor's custom rows (issue #168). Lists stay in display order, so what the editor shows
 * is what gets saved. A group or subgroup only exists through its rows.
 */
object SpecRows {

    fun open(specs: List<CustomSpec>, groupByLabel: Map<String, String>): List<SpecRow> =
        ordered(specs.mapIndexed { i, spec -> SpecRow(i.toLong(), spec, SpecPresets.effectiveGroup(spec, groupByLabel)) })

    fun sections(rows: List<SpecRow>): List<SpecSection<SpecRow>> = SpecLayout.sections(rows, { it.group }, { it.subgroup })

    private fun ordered(rows: List<SpecRow>): List<SpecRow> = sections(rows).flatMap { s -> s.blocks.flatMap { it.rows } }

    /**
     * The rows to save: [original] untouched when nothing changed since [opened], so its order isn't rewritten. Otherwise
     * a row without a group of its own gets the one it is shown in: Vectura Garage Server doesn't know the presets.
     */
    fun save(rows: List<SpecRow>, opened: List<SpecRow>, original: List<CustomSpec>): List<CustomSpec> =
        if (rows == opened) original else rows.map { it.spec.copy(group = it.spec.group ?: it.group) }

    /** Appends a row at the end of [group] / [subgroup]. */
    fun add(rows: List<SpecRow>, group: String, subgroup: String? = null, label: String = ""): List<SpecRow> {
        val id = (rows.maxOfOrNull { it.id } ?: -1) + 1
        return ordered(rows + SpecRow(id, CustomSpec(label = label, group = group, subgroup = subgroup), group))
    }

    fun setLabel(rows: List<SpecRow>, id: Long, label: String): List<SpecRow> =
        update(rows, id) { it.copy(spec = it.spec.copy(label = label)) }

    fun setValue(rows: List<SpecRow>, id: Long, value: String): List<SpecRow> =
        update(rows, id) { it.copy(spec = it.spec.copy(value = value)) }

    fun remove(rows: List<SpecRow>, id: Long): List<SpecRow> = ordered(rows.filterNot { it.id == id })

    /** Moves a row to the end of another group or subgroup; label and value stay. */
    fun moveTo(rows: List<SpecRow>, id: Long, group: String, subgroup: String?): List<SpecRow> {
        val row = rows.firstOrNull { it.id == id } ?: return rows
        if (row.group == group && row.subgroup == subgroup) return rows
        return ordered(rows - row + row.placed(group, subgroup))
    }

    /** The ids of the rows [id] can be reordered with, itself included, in order. */
    fun block(rows: List<SpecRow>, id: Long): List<Long> {
        val row = rows.firstOrNull { it.id == id } ?: return emptyList()
        return rows.filter { it.group == row.group && it.subgroup == row.subgroup }.map { it.id }
    }

    /** Puts [id] in the place of [target], a row of the same block. */
    fun reorder(rows: List<SpecRow>, id: Long, target: Long): List<SpecRow> {
        if (id == target || target !in block(rows, id)) return rows
        val from = rows.indexOfFirst { it.id == id }
        val to = rows.indexOfFirst { it.id == target }
        return rows.toMutableList().apply { add(to, removeAt(from)) }
    }

    /** One step up ([delta] -1) or down (+1) inside the block; unchanged at its ends. */
    fun step(rows: List<SpecRow>, id: Long, delta: Int): List<SpecRow> {
        val block = block(rows, id)
        return block.getOrNull(block.indexOf(id) + delta)?.let { reorder(rows, id, it) } ?: rows
    }

    fun groupNames(rows: List<SpecRow>): List<String> = rows.mapNotNull { CustomSpecGroup.customName(it.group) }.distinct()

    fun subgroupNames(rows: List<SpecRow>, group: String): List<String> =
        rows.filter { it.group == group }.mapNotNull { it.subgroup }.distinct()

    /** True when [name] is another entry of [names], ignoring case; [current] may change its own spelling. */
    fun isTaken(name: String, names: List<String>, current: String? = null): Boolean =
        names.any { it != current && it.equals(name.trim(), ignoreCase = true) }

    fun renameGroup(rows: List<SpecRow>, group: String, name: String): List<SpecRow> =
        rows.map { if (it.group == group) it.placed(CustomSpecGroup.custom(name), it.subgroup) else it }

    /** Deletes a user-made group; its rows go to the end of "Other specs", in their subgroups. */
    fun deleteGroup(rows: List<SpecRow>, group: String): List<SpecRow> {
        val (moved, rest) = rows.partition { it.group == group }
        return ordered(rest + moved.map { it.placed(CustomSpecGroup.OTHER, it.subgroup) })
    }

    fun renameSubgroup(rows: List<SpecRow>, group: String, subgroup: String, name: String): List<SpecRow> =
        rows.map { if (it.group == group && it.subgroup == subgroup) it.placed(group, name.trim()) else it }

    /** Deletes a subgroup; its rows stay in the group, after the ones without a subgroup. */
    fun deleteSubgroup(rows: List<SpecRow>, group: String, subgroup: String): List<SpecRow> {
        val (moved, rest) = rows.partition { it.group == group && it.subgroup == subgroup }
        return ordered(rest + moved.map { it.placed(group, null) })
    }

    private fun SpecRow.placed(group: String, subgroup: String?) =
        copy(spec = spec.copy(group = group, subgroup = subgroup), group = group)

    private fun update(rows: List<SpecRow>, id: Long, change: (SpecRow) -> SpecRow) = rows.map { if (it.id == id) change(it) else it }
}
