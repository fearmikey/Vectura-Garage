package com.fearmikey.garage.ui.vehicle

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.SaverScope
import com.fearmikey.garage.data.local.entity.CustomSpec
import com.fearmikey.garage.data.local.entity.CustomSpecGroup
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import java.lang.reflect.Modifier

/** The Specs editor's edits come back complete after a rotation or after Android closed the app. */
class SpecEditorSaversTest {

    /** Accepts what a Bundle takes from these savers. */
    private val scope = SaverScope { it is String || it is Long || it is ArrayList<*> }

    private fun <T : Any> roundTrip(saver: Saver<T, Any>, value: T): T? =
        saver.restore(checkNotNull(with(saver) { scope.save(value) }))

    private val customSpecs = listOf(
        CustomSpec("Power", "500", "engine", "Locked"),
        CustomSpec("", "", null, null),
        CustomSpec("Screen", " LCD ", CustomSpecGroup.custom("Panel")),
    )

    @Test
    fun vehicleSpecs_everyColumnComesBack() {
        val full = VehicleSpecs(vehicleId = 7, customSpecs = customSpecs, uuid = "u-1", updatedAt = 99)
        // Gives every text column its own value, so a swapped or forgotten one fails.
        val textColumns = VehicleSpecs::class.java.declaredFields
            .filter { !Modifier.isStatic(it.modifiers) && it.type == String::class.java }
        textColumns.forEach { it.isAccessible = true; it.set(full, "value of ${it.name}") }

        val restored = roundTrip(vehicleSpecsSaver, full)

        assertEquals(full, restored)
        textColumns.forEach { assertNotNull(it.name, it.get(restored)) }
    }

    @Test
    fun vehicleSpecs_emptyStaysEmpty() {
        val empty = VehicleSpecs(vehicleId = 7)
        assertEquals(empty, roundTrip(vehicleSpecsSaver, empty))
    }

    @Test
    fun specRows_keepIdsOrderAndGroups() {
        val opened = SpecRows.open(customSpecs, emptyMap())
        val edited = SpecRows.setValue(SpecRows.add(opened, CustomSpecGroup.BATTERY, "Pack", "Cells"), 0, "750")
        assertEquals(edited, roundTrip(specRowsSaver, edited))
        assertEquals(emptyList<SpecRow>(), roundTrip(specRowsSaver, emptyList<SpecRow>()))
    }
}
