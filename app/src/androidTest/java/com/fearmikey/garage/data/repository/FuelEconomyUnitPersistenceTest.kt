package com.fearmikey.garage.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.fearmikey.garage.data.local.PreferencesManager
import com.fearmikey.garage.data.sync.SettingsSync
import com.fearmikey.garage.ui.util.FuelEconomyUnit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FuelEconomyUnitPersistenceTest {

    // Run on a disposable test device with sync disabled: this uses the real app DataStore.
    @Test
    fun kmPerLiterIsSavedAndSurvivesUnitSwitches() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = PreferencesManager(context)
        val repository: PreferencesRepository = PreferencesRepositoryImpl(manager)

        withTimeout(10_000) {
            val originalUnits = manager.unitsType.first()
            val originalSetting = manager.fuelEconomySetting.first()
            try {
                repository.setUnitsType("metric")
                repository.setFuelEconomySetting(FuelEconomyUnit.SETTING_L_100KM)
                assertEquals(FuelEconomyUnit.LITERS_PER_100KM, repository.fuelEconomyUnit.first())

                repository.setFuelEconomySetting(FuelEconomyUnit.SETTING_KM_L)
                val reopened: PreferencesRepository = PreferencesRepositoryImpl(PreferencesManager(context))
                assertEquals(FuelEconomyUnit.KM_PER_LITER, reopened.fuelEconomyUnit.first())
                assertEquals("km_l", manager.readSharedSettings().getValue(SettingsSync.FUEL_ECONOMY_UNIT).raw)

                repository.setUnitsType("imperial")
                assertEquals(FuelEconomyUnit.MPG_US, repository.fuelEconomyUnit.first())
                repository.setUnitsType("uk_mixed")
                assertEquals(FuelEconomyUnit.MPG_UK, repository.fuelEconomyUnit.first())
                repository.setUnitsType("metric")
                assertEquals(FuelEconomyUnit.KM_PER_LITER, repository.fuelEconomyUnit.first())
            } finally {
                manager.setUnitsType(originalUnits)
                manager.setFuelEconomySetting(originalSetting)
            }
        }
    }
}
