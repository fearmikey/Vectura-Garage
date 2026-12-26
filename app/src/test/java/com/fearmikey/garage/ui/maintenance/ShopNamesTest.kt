package com.fearmikey.garage.ui.maintenance

import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import org.junit.Assert.assertEquals
import org.junit.Test

/** The "Shop / garage" field's cleaning and suggestions, and "Save and add another" (discussion #131). */
class ShopNamesTest {

    private val known = listOf("Joe's Garage", "Quick Lube", "joe's garage", "Tire Kingdom", "", "  ", "Dealer - Toyota of Austin")

    @Test
    fun `clean trims and collapses repeated spaces`() {
        assertEquals("Joe's Garage", ShopNames.clean("  Joe's   Garage "))
        assertEquals("", ShopNames.clean("   "))
    }

    @Test
    fun `canonical reuses the spelling already saved for the same shop`() {
        assertEquals("Joe's Garage", ShopNames.canonical(" JOE'S  garage", known))
        assertEquals("New Place", ShopNames.canonical("New  Place ", known))
        assertEquals("", ShopNames.canonical("  ", known))
    }

    @Test
    fun `blank input lists the most recent shops once each`() {
        assertEquals(
            listOf("Joe's Garage", "Quick Lube", "Tire Kingdom", "Dealer - Toyota of Austin"),
            ShopNames.suggestions(known, ""),
        )
        assertEquals(listOf("Joe's Garage", "Quick Lube"), ShopNames.suggestions(known, " ", limit = 2))
    }

    @Test
    fun `typed text suggests prefix matches before names containing it`() {
        assertEquals(listOf("Tire Kingdom", "Dealer - Toyota of Austin"), ShopNames.suggestions(known, "t"))
        assertEquals(listOf("Quick Lube"), ShopNames.suggestions(known, "LUBE"))
        assertEquals(emptyList<String>(), ShopNames.suggestions(known, "nothing like it"))
    }

    @Test
    fun `the name typed in full is not suggested again`() {
        assertEquals(emptyList<String>(), ShopNames.suggestions(known, "quick lube"))
    }

    @Test
    fun `next job keeps the visit's date, odometer and shop only`() {
        val oil = MaintenanceRecord(
            id = 5, vehicleId = 1, date = 1_700_000_000_000, mileage = 52_000.0, description = "Oil change", cost = 79.0,
            category = MaintenanceCategory.FLUIDS, taskName = "Oil change", notes = "5W-30", shop = "Joe's Garage",
        )
        assertEquals(VisitPrefill(date = 1_700_000_000_000, mileage = 52_000.0, shop = "Joe's Garage"), oil.nextJobPrefill())
        // An unknown odometer stays unknown for the next job.
        assertEquals(0.0, oil.copy(mileage = 0.0).nextJobPrefill().mileage, 0.0)
    }

    @Test
    fun `timeline search finds records by shop`() {
        val records = listOf(
            MaintenanceRecord(id = 1, vehicleId = 1, date = 1, mileage = 1.0, description = "Oil change", cost = 1.0, category = MaintenanceCategory.FLUIDS, shop = "Joe's Garage"),
            MaintenanceRecord(id = 2, vehicleId = 1, date = 2, mileage = 2.0, description = "Wipers", cost = 1.0, category = MaintenanceCategory.OTHER),
        )
        assertEquals(listOf(1L), TimelineFilter(query = "joe").apply(records).map { it.id })
    }
}
