package com.fearmikey.garage.ui.vehicle

import com.fearmikey.garage.R
import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.CustomSpecGroup
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import com.fearmikey.garage.ui.util.UnitSystem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Order, groups and subgroups of the custom specs (issue #168). */
class SpecRowsTest {

    private val panel = CustomSpecGroup.custom("Panel")
    private val byLabel = mapOf("range" to CustomSpecGroup.BATTERY)

    private val specs = listOf(
        CustomSpec("Note", "x"),
        CustomSpec("Screen", "LCD", panel),
        CustomSpec("Gear 1", "25", "engine", "Unlocked"),
        CustomSpec("Power", "500", "engine"),
        CustomSpec("Range", "40 km"),
        CustomSpec("Gear 1", "20", "engine", "Locked"),
        CustomSpec("Peak", "900", "engine"),
        CustomSpec("Gear 2", "35", "engine", "Unlocked"),
    )

    private fun open(list: List<CustomSpec> = specs) = SpecRows.open(list, byLabel)
    private fun List<SpecRow>.values() = map { it.spec.value }
    private fun List<SpecRow>.idOf(value: String) = first { it.spec.value == value }.id

    @Test
    fun open_sortsRowsIntoTheTabsOrder() {
        // Engine (loose rows, then subgroups by first appearance), Battery (by its preset label), the user's group, Other.
        assertEquals(listOf("500", "900", "25", "35", "20", "40 km", "LCD", "x"), open().values())
    }

    @Test
    fun editorAndTabShowTheSameOrder() {
        val rows = SpecRows.moveTo(SpecRows.step(open(), open().idOf("900"), -1), open().idOf("x"), panel, "Notes")
        val saved = VehicleSpecs(vehicleId = 1, customSpecs = SpecRows.save(rows, open(), specs))
        val tab = SpecSheet.groups(saved, UnitSystem.METRIC, false, byLabel) { it.toString() }
        assertEquals(rows.values(), tab.flatMap { g -> g.blocks.flatMap { it.rows } }.map { it.second })
        assertEquals(listOf("900", "500", "25", "35", "20", "40 km", "LCD", "x"), rows.values())
        assertEquals(listOf("engine", "battery", panel), tab.map { it.key })
        assertEquals("Panel", tab.last().title)
        assertEquals(listOf(null, "Notes"), tab.last().blocks.map { it.subgroup })
        // Saving and opening again changes nothing.
        assertEquals(rows.values(), open(saved.customSpecs).values())
    }

    @Test
    fun save_keepsTheStoredListWhenNothingChanged() {
        val opened = open()
        assertSame(specs, SpecRows.save(opened, opened, specs))
        val there = SpecRows.step(opened, opened.idOf("500"), 1)
        assertSame(specs, SpecRows.save(SpecRows.step(there, opened.idOf("500"), -1), opened, specs))
    }

    @Test
    fun setLabel_neverMovesTheRowToAnotherGroup() {
        fun renamed(value: String, label: String): CustomSpec {
            val rows = SpecRows.setLabel(open(), open().idOf(value), label)
            assertEquals(open().map { it.id }, rows.map { it.id })
            return SpecRows.save(rows, open(), specs).first { it.value == value }
        }
        assertEquals(CustomSpec("Range", "x", CustomSpecGroup.OTHER), renamed("x", "Range"))
        // A preset row that had no group of its own stays in the preset's group.
        assertEquals(CustomSpec("Autonomy", "40 km", CustomSpecGroup.BATTERY), renamed("40 km", "Autonomy"))
    }

    @Test
    fun setValue_keepsAnUnknownGroupFromANewerVersion() {
        val rows = open(listOf(CustomSpec("Coolant", "5 L", "cooling")))
        assertEquals(CustomSpecGroup.OTHER, rows.single().group)
        assertEquals("cooling", SpecRows.setValue(rows, 0, "6 L").single().spec.group)
    }

    @Test
    fun step_staysInsideTheSubgroup() {
        val rows = open()
        assertEquals(rows, SpecRows.step(rows, rows.idOf("25"), -1))
        assertEquals(rows, SpecRows.step(rows, rows.idOf("35"), 1))
        assertEquals(listOf("500", "900", "35", "25", "20", "40 km", "LCD", "x"), SpecRows.step(rows, rows.idOf("25"), 1).values())
    }

    @Test
    fun reorder_refusesRowsOfOtherBlocks() {
        val rows = open()
        assertEquals(rows, SpecRows.reorder(rows, rows.idOf("25"), rows.idOf("20")))
        assertEquals(rows, SpecRows.reorder(rows, rows.idOf("25"), 99))
    }

    @Test
    fun moveTo_keepsLabelAndValueAndGoesLast() {
        val rows = open()
        val moved = SpecRows.moveTo(rows, rows.idOf("500"), "engine", "Locked")
        assertEquals(listOf("900", "25", "35", "20", "500", "40 km", "LCD", "x"), moved.values())
        assertEquals(CustomSpec("Power", "500", "engine", "Locked"), moved.first { it.spec.value == "500" }.spec)
    }

    @Test
    fun add_putsTheRowInItsGroup() {
        val rows = SpecRows.add(open(), CustomSpecGroup.ELECTRICAL, label = "Controller")
        val added = rows.single { it.spec.label == "Controller" }
        assertEquals(CustomSpec("Controller", "", "electrical"), added.spec)
        assertEquals(6, rows.indexOf(added)) // after Battery, before the user's group
        assertEquals(rows.size, rows.map { it.id }.toSet().size)
    }

    @Test
    fun manufacturing_takesSpecsAndSubgroups() {
        val opened = open()
        val moved = SpecRows.moveTo(SpecRows.add(opened, "manufacturing", label = "Year"), opened.idOf("x"), "manufacturing", "Importer")
        val saved = SpecRows.save(moved, opened, specs)
        assertEquals(listOf(CustomSpec("Year", "", "manufacturing"), CustomSpec("Note", "x", "manufacturing", "Importer")), saved.slice(6..7))
        // After opening again they are still there, between Battery and the user's group, and not in Other.
        val again = open(saved)
        assertEquals(listOf("battery", "manufacturing", "manufacturing", panel), again.drop(5).map { it.group })
        assertEquals(listOf("Importer"), SpecRows.subgroupNames(again, "manufacturing"))
        val tab = SpecSheet.groups(
            VehicleSpecs(vehicleId = 1, manufacturer = "Acme", customSpecs = saved), UnitSystem.METRIC, false, byLabel,
        ) { it.toString() }.single { it.key == "manufacturing" }
        assertEquals(R.string.specs_group_manufacturing.toString(), tab.title)
        assertEquals(listOf(R.string.specs_manufacturer.toString() to "Acme", "Year" to ""), tab.blocks.first().rows)
        assertEquals(listOf("Note" to "x"), tab.blocks.last().rows)
    }

    @Test
    fun renameGroup_keepsRowsSubgroupsAndPlace() {
        val two = open(listOf(CustomSpec("A", "1", panel, "S"), CustomSpec("B", "2", "custom:Second")))
        val renamed = SpecRows.renameGroup(two, panel, " Dash ")
        assertEquals(listOf("custom:Dash", "custom:Second"), renamed.map { it.spec.group })
        assertEquals("S", renamed.first().subgroup)
    }

    @Test
    fun deleteGroup_movesRowsToTheEndOfOther() {
        val rows = open(specs + CustomSpec("Lamp", "LED", panel, "Front"))
        val left = SpecRows.deleteGroup(rows, panel)
        assertEquals(rows.size, left.size)
        assertEquals(listOf("x", "LCD", "LED"), left.takeLast(3).values())
        assertEquals(CustomSpec("Lamp", "LED", "other", "Front"), left.last().spec)
    }

    @Test
    fun subgroups_renameAndDeleteTouchOnlyTheirGroup() {
        val rows = open(specs + CustomSpec("Lock", "yes", panel, "Locked"))
        val renamed = SpecRows.renameSubgroup(rows, "engine", "Locked", "Limited")
        assertEquals(listOf("Unlocked", "Limited"), SpecRows.subgroupNames(renamed, "engine"))
        assertEquals(listOf("Locked"), SpecRows.subgroupNames(renamed, panel))
        val deleted = SpecRows.deleteSubgroup(rows, "engine", "Unlocked")
        assertEquals(listOf("500", "900", "25", "35", "20"), deleted.values().take(5))
        assertEquals(CustomSpec("Gear 1", "25", "engine"), deleted.first { it.spec.value == "25" }.spec)
    }

    @Test
    fun names_areTakenIgnoringCaseButMayChangeTheirOwnSpelling() {
        assertTrue(SpecRows.isTaken(" panel ", listOf("Panel")))
        assertFalse(SpecRows.isTaken("panel", listOf("Panel"), current = "Panel"))
        // A fixed group's name is free: the two are stored differently.
        assertFalse(SpecRows.isTaken("Battery", SpecRows.groupNames(open())))
    }

    @Test
    fun sheet_putsStandardFieldsBeforeCustomRowsAndSkipsEmptyGroups() {
        val groups = SpecSheet.groups(
            VehicleSpecs(vehicleId = 1, fuelType = "Electric", customSpecs = listOf(CustomSpec("Power", "500", "engine"), CustomSpec(" ", ""))),
            UnitSystem.METRIC,
            false,
            emptyMap(),
        ) { it.toString() }
        assertEquals(1, groups.size)
        assertEquals(listOf(R.string.specs_fuel_type.toString() to "Electric", "Power" to "500"), groups.single().blocks.single().rows)
    }
}
