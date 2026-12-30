package com.fearmikey.garage.data.schedule

import com.fearmikey.garage.data.local.entity.MaintenanceCategory
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.Vehicle
import com.fearmikey.garage.data.local.entity.VehicleType
import com.fearmikey.garage.data.repository.ReminderStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

/** The built-in monthly tire pressure check (discussion #188). Vectura Garage Server has the same test. */
class TirePressureCheckTest {
    private val task = TirePressureCheck.TASK_NAME
    private val car = Vehicle(id = 1, make = "Honda", model = "Civic")
    private val bike = Vehicle(id = 2, make = "Honda", model = "CB650R", vehicleType = VehicleType.MOTORCYCLE)
    private fun day(d: String) = LocalDate.parse(d).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun record(description: String, taskName: String? = null) = MaintenanceRecord(
        vehicleId = 1, date = day("2026-03-10"), mileage = 20_000.0, description = description, cost = 0.0,
        category = MaintenanceCategory.TIRES, taskName = taskName,
    )

    private fun schedule(
        vehicle: Vehicle = car,
        records: List<MaintenanceRecord> = emptyList(),
        custom: List<MaintenanceRule> = emptyList(),
        now: String = "2026-03-12",
        days: Int = 10,
    ) = MaintenanceScheduleEngine.suggestionsFor(
        vehicle, latestMileage = 20_100.0, records = records, customRules = custom, now = day(now), upcomingWindowDays = days,
    )

    private fun List<MaintenanceSuggestion>.of(name: String) = single { it.rule.taskName == name }

    @Test
    fun `every vehicle has one monthly check without a mileage interval`() {
        for (vehicle in listOf(car, bike)) {
            val rule = schedule(vehicle).of(task).rule
            assertEquals(1, rule.intervalMonths)
            assertNull(rule.intervalMiles)
            assertEquals(MaintenanceCategory.TIRES, rule.category)
        }
        assertEquals(1, schedule(Vehicle(id = 3, make = "Tesla", model = "Model 3")).count { it.rule.taskName == task })
    }

    @Test
    fun `never logged is never due, even with the longest reminder window`() {
        // Notifications, widgets and tab alerts all use only overdue and upcoming items.
        for (days in listOf(10, 30, 365)) {
            val check = schedule(days = days).of(task)
            assertTrue(check.neverLogged)
            assertEquals(ReminderStatus.OK, check.status)
            assertNull(check.nextDueDate)
        }
    }

    @Test
    fun `a logged check is due one calendar month later`() {
        val records = listOf(record("Tire Pressure Check", task))
        assertEquals(day("2026-04-10"), schedule(records = records).of(task).nextDueDate)
        assertEquals(ReminderStatus.OK, schedule(records = records).of(task).status)
        assertEquals(ReminderStatus.UPCOMING, schedule(records = records, now = "2026-04-05").of(task).status)
        assertEquals(ReminderStatus.OVERDUE, schedule(records = records, now = "2026-04-11").of(task).status)
    }

    @Test
    fun `other tire work does not count as a pressure check`() {
        for (r in listOf(record("tire"), record("Tires"), record("Tire check"), record("New tires"), record("x", "Tire Replacement"), record("x", "Rotation and Balance"))) {
            assertTrue(r.toString(), schedule(records = listOf(r)).of(task).neverLogged)
        }
        assertFalse(schedule(records = listOf(record("Checked the pressure"))).of(task).neverLogged)
    }

    @Test
    fun `a pressure check does not count as replacement or rotation`() {
        for (r in listOf(record("Tire Pressure Check", task), record("Checked tire pressure"), record("Tire pressure check"))) {
            val s = schedule(records = listOf(r))
            assertFalse(s.of(task).neverLogged)
            assertTrue(r.toString(), s.of("Tire Replacement").neverLogged)
            assertTrue(r.toString(), s.of("Rotation and Balance").neverLogged)
        }
        // New tires whose note mentions the pressure are still a replacement.
        assertFalse(schedule(records = listOf(record("Replaced all tires, set pressure to 35"))).of("Tire Replacement").neverLogged)
    }

    @Test
    fun `the user's own pressure rule replaces the built-in one`() {
        for (template in MaintenanceScheduleTemplates.templates) for (rule in template.rules.filter { it.taskName.contains("Pressure") }) {
            val custom = MaintenanceRule(rule.taskName, rule.category, rule.intervalMiles, rule.intervalMonths, isCustom = true)
            val names = schedule(bike, custom = listOf(custom)).map { it.rule.taskName }.filter { it.contains("pressure", ignoreCase = true) }
            assertEquals(listOf(rule.taskName), names)
        }
        // A rule of the same name overrides it, as for every built-in task.
        val own = schedule(custom = listOf(MaintenanceRule("tire pressure  check", MaintenanceCategory.TIRES, intervalMonths = 2, isCustom = true)))
            .single { TirePressureCheck.isTask(it.rule.taskName) }
        assertEquals(2, own.rule.intervalMonths)
        assertTrue(own.overridesBuiltIn)
        // Other pressures don't hide it.
        assertEquals(1, schedule(custom = listOf(MaintenanceRule("Fuel pressure test", MaintenanceCategory.OTHER, intervalMonths = 2, isCustom = true))).count { it.rule.taskName == task })
    }
}
