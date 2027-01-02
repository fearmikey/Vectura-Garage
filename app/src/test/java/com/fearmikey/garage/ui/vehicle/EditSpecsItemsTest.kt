package com.fearmikey.garage.ui.vehicle

import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.CustomSpecGroup
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the Specs editor lists while its groups are closed or open (issue #176). */
class EditSpecsItemsTest {

    private val panel = CustomSpecGroup.custom("Panel")
    private val rows = SpecRows.open(
        listOf(
            CustomSpec("Power", "500", "engine"),
            CustomSpec("Gear 1", "20", "engine", "Locked"),
            CustomSpec("Gear 2", " ", "engine", "Locked"),
            CustomSpec("Screen", "LCD", panel),
        ),
        emptyMap(),
    )
    private val allGroups = SpecLayout.groupOrder(rows.map { it.group })

    private fun List<EditorItem>.groups() = filterIsInstance<EditorItem.GroupHeader>().map { it.group }

    @Test
    fun closedGroups_showOnlyTheirHeaders() {
        val items = editorItems(rows, emptySet())
        assertTrue(items.all { it is EditorItem.GroupHeader })
        assertEquals(allGroups, items.groups())
        assertTrue("manufacturing" in items.groups() && panel in items.groups())
    }

    @Test
    fun anOpenGroup_showsItsFieldsSpecsAndSubgroups() {
        val items = editorItems(rows, setOf("engine"))
        assertEquals(allGroups, items.groups())
        val inside = items.drop(1).takeWhile { it !is EditorItem.GroupHeader }
        assertEquals(items.size - allGroups.size, inside.size)
        assertEquals(6, inside.count { it is EditorItem.Field })
        assertEquals(listOf("Power", "Gear 1", "Gear 2"), inside.filterIsInstance<EditorItem.Spec>().map { it.row.spec.label })
        assertEquals(listOf("Locked"), inside.filterIsInstance<EditorItem.SubgroupHeader>().map { it.subgroup })
        assertEquals(listOf(null, "Locked"), inside.filterIsInstance<EditorItem.AddSpec>().map { it.subgroup })
    }

    @Test
    fun severalGroupsCanBeOpen_andKeysStayUnique() {
        val items = editorItems(rows, allGroups.toSet())
        assertEquals(rows.map { it.id }, items.filterIsInstance<EditorItem.Spec>().map { it.row.id })
        assertEquals(items.size, items.map { it.key }.toSet().size)
        // Every group takes specs of the user's own, Manufacturing included (issue #198).
        assertEquals(allGroups, items.filterIsInstance<EditorItem.AddSpec>().filter { it.subgroup == null }.map { it.group })
    }

    @Test
    fun filledSpecCount_countsFieldsAndSpecsWithAValue() {
        val fields = VehicleSpecs(vehicleId = 1, engineHp = "2", fuelType = "Electric", transmissionStyle = " ", plantCity = "Shenzhen")
        assertEquals(4, filledSpecCount("engine", fields, rows)) // hp, fuel type, Power, Gear 1
        assertEquals(1, filledSpecCount("manufacturing", fields, rows))
        assertEquals(1, filledSpecCount(panel, fields, rows))
        assertEquals(0, filledSpecCount(CustomSpecGroup.OTHER, fields, rows))
    }
}
