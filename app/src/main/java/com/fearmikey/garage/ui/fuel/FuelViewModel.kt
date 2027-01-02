package com.fearmikey.garage.ui.fuel

import android.content.Context
import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.garage.data.fuel.BatteryHealthSummary
import com.fearmikey.garage.data.fuel.ChargingCalculator
import com.fearmikey.garage.data.fuel.ChargingEfficiencyEntry
import com.fearmikey.garage.data.fuel.FuelEconomyCalculator
import com.fearmikey.garage.data.fuel.FuelEconomyEntry
import com.fearmikey.garage.data.fuel.GpsDistanceCalculator
import com.fearmikey.garage.data.fuel.OdometerBase
import com.fearmikey.garage.data.fuel.GpsFuelSummary
import com.fearmikey.garage.data.fuel.TankEconomy
import com.fearmikey.garage.data.fuel.TankStats
import com.fearmikey.garage.data.fuel.TripSpan
import com.fearmikey.garage.data.local.entity.ChargingRecord
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.MaintenanceAttachment
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.TripRecord
import com.fearmikey.garage.data.local.entity.Vehicle
import com.fearmikey.garage.data.local.entity.VehicleSpecs
import com.fearmikey.garage.data.local.entity.VoltagePoint
import com.fearmikey.garage.data.repository.ChargingRepository
import com.fearmikey.garage.data.repository.FuelRepository
import com.fearmikey.garage.data.repository.MaintenanceRepository
import com.fearmikey.garage.data.repository.PreferencesRepository
import com.fearmikey.garage.data.repository.TripRepository
import com.fearmikey.garage.data.repository.VehicleRepository
import com.fearmikey.garage.notification.WorkScheduler
import com.fearmikey.garage.ui.components.CapturedPhotos
import com.fearmikey.garage.ui.navigation.Destinations
import com.fearmikey.garage.ui.util.AppCurrency
import com.fearmikey.garage.ui.util.FuelEconomyUnit
import com.fearmikey.garage.ui.util.TankFuels
import com.fearmikey.garage.ui.util.UnitSystem
import com.fearmikey.garage.ui.util.tankFuels
import com.fearmikey.garage.widget.WidgetRefresher
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import com.fearmikey.garage.di.ApplicationScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import java.io.File
import java.time.ZoneId
import javax.inject.Inject

data class FuelUiState(
    val records: List<FuelRecord> = emptyList(),
    /** Segment MPG for the fill-up that *completed* it, keyed by [FuelRecord.id]. */
    val mpgByRecordId: Map<Long, Double> = emptyMap(),
    /** Odometer of the fill-up before each one, for the distance on its card (issue #193). */
    val previousMileageByRecordId: Map<Long, Double> = emptyMap(),
    /** Fuel cost per mile of each full-tank segment; empty with a second tank, which counts both fuels' miles. */
    val costPerMileByRecordId: Map<Long, Double> = emptyMap(),
    /** Fill-ups whose economy looks like a fill-up before them was never logged (a hint only). */
    val likelyMissedIds: Set<Long> = emptySet(),
    /** Full-tank economy segments, oldest first; drives the trend chart. */
    val fuelEntries: List<FuelEconomyEntry> = emptyList(),
    val averageMpg: Double? = null,
    val bestMpg: Double? = null,
    val worstMpg: Double? = null,
    val totalSpent: Double = 0.0,
    /**
     * Discussion #185: the vehicle has a second tank. The figures are then per tank in [tankStats] and
     * [averageMpg], [bestMpg] and [worstMpg] stay null, since two fuels have no common economy.
     */
    val hasSecondTank: Boolean = false,
    val tankFuels: TankFuels = TankFuels(),
    val tankStats: List<TankStats> = emptyList(),
    /** Cost of both fuels per mile; only for a vehicle with a second tank. */
    val fuelCostPerMile: Double? = null,
    val unitSystem: UnitSystem = UnitSystem.IMPERIAL,
    val economyUnit: FuelEconomyUnit = FuelEconomyUnit.MPG_US,
    val currencySymbol: String = "$",
    // EV & PHEV Support fields
    val isEvOrPhev: Boolean = false,
    val isPureEv: Boolean = false,
    val chargingRecords: List<ChargingRecord> = emptyList(),
    /** Charging efficiency segments, oldest first; drives the charging trend chart. */
    val chargingEntries: List<ChargingEfficiencyEntry> = emptyList(),
    val averageWhPerMi: Double? = null,
    val averageKwhPer100Km: Double? = null,
    val averageMpge: Double? = null,
    val totalChargingSpent: Double = 0.0,
    val batteryHealth: BatteryHealthSummary = BatteryHealthSummary(),
    /** Every odometer reading (maintenance, fuel, charging) for the fill-up sheet's trip distance mode. */
    val odometerReadings: List<OdometerReading> = emptyList(),
    /** The vehicle's initial mileage, checked only while nothing dated has been logged (issue #118). */
    val initialMileage: Double? = null,
    /** Last distance entry mode chosen in the fill-up sheet (true = trip distance). */
    val fuelTripDistanceMode: Boolean = false,
    /** Issue #113: trip (GPS) distance between fill-ups is turned on in Settings (off by default). */
    val gpsDistanceEnabled: Boolean = false,
    /** Trip distance per fill-up interval and GPS consumption per segment; empty while [gpsDistanceEnabled] is off. */
    val gps: GpsFuelSummary = GpsFuelSummary(),
    /** The vehicle's trips in canonical miles (empty while [gpsDistanceEnabled] is off); phase 2 odometer estimates. */
    val tripSpans: List<TripSpan> = emptyList(),
    /** Battery % by voltage for "From voltage" in the charging form (issue #168); empty until set up. */
    val batteryVoltageTable: List<VoltagePoint> = emptyList(),
    /** False only for the placeholder state shown before the database has emitted. */
    val isLoaded: Boolean = false,
)

@HiltViewModel
class FuelViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val fuelRepository: FuelRepository,
    private val chargingRepository: ChargingRepository,
    private val vehicleRepository: VehicleRepository,
    maintenanceRepository: MaintenanceRepository,
    tripRepository: TripRepository,
    private val preferencesRepository: PreferencesRepository,
    @ApplicationContext private val context: Context,
    /**
     * Deletes run after an Undo window and may land as the screen closes, and copying a receipt takes a
     * moment after Save, so both outlive the ViewModel.
     */
    @ApplicationScope private val appScope: CoroutineScope,
) : ViewModel() {

    val vehicleId: Long = checkNotNull(savedStateHandle[Destinations.VEHICLE_ID_ARG])

    val uiState: StateFlow<FuelUiState> = combine(
        fuelRepository.getRecordsForVehicle(vehicleId),
        chargingRepository.getRecordsForVehicle(vehicleId),
        vehicleRepository.getVehicleById(vehicleId),
        vehicleRepository.getVehicleSpecs(vehicleId),
        preferencesRepository.unitSystem,
        preferencesRepository.appCurrency,
        maintenanceRepository.getRecordsForVehicle(vehicleId),
        preferencesRepository.fuelTripDistanceMode,
        tripRepository.getTripsForVehicle(vehicleId),
        preferencesRepository.fuelGpsDistance,
        preferencesRepository.fuelEconomyUnit,
    ) { array ->
        @Suppress("UNCHECKED_CAST")
        val fuelRecords = array[0] as List<FuelRecord>
        @Suppress("UNCHECKED_CAST")
        val chargingRecords = array[1] as List<ChargingRecord>
        val vehicle = array[2] as Vehicle?
        val specs = array[3] as VehicleSpecs?
        val unitSystem = array[4] as UnitSystem
        val currency = array[5] as AppCurrency
        @Suppress("UNCHECKED_CAST")
        val maintenanceRecords = array[6] as List<MaintenanceRecord>
        val fuelTripDistanceMode = array[7] as Boolean
        @Suppress("UNCHECKED_CAST")
        val trips = array[8] as List<TripRecord>
        val gpsDistanceEnabled = array[9] as Boolean
        val tripSpans = if (gpsDistanceEnabled) GpsDistanceCalculator.tripSpans(trips, unitSystem) else emptyList()

        val isEvOrPhev = (specs?.isEvOrPhev() == true) || isVehicleEvByDetails(vehicle, specs)
        val isPureEv = vehicle?.isPureEv(specs) == true

        val hasSecondTank = vehicle?.hasSecondTank == true
        val fuelEntries = FuelEconomyCalculator.entriesFor(fuelRecords, hasSecondTank)
        val chargingEntries = ChargingCalculator.entriesFor(chargingRecords)
        val batteryHealth = ChargingCalculator.computeBatteryHealth(chargingRecords)

        FuelUiState(
            records = fuelRecords,
            mpgByRecordId = fuelEntries.associateBy({ it.record.id }) { it.mpg },
            previousMileageByRecordId = FuelEconomyCalculator.previousFillUpMileage(fuelRecords),
            costPerMileByRecordId = if (hasSecondTank) {
                emptyMap()
            } else {
                fuelEntries.mapNotNull { e -> e.costPerMile?.let { e.record.id to it } }.toMap()
            },
            // With two fuels a high figure usually means driving on the other one, not a missing fill-up.
            likelyMissedIds = if (hasSecondTank) emptySet() else FuelEconomyCalculator.likelyMissedRecordIds(fuelEntries),
            fuelEntries = fuelEntries,
            averageMpg = FuelEconomyCalculator.averageMpg(fuelEntries).takeUnless { hasSecondTank },
            bestMpg = FuelEconomyCalculator.bestMpg(fuelEntries).takeUnless { hasSecondTank },
            worstMpg = FuelEconomyCalculator.worstMpg(fuelEntries).takeUnless { hasSecondTank },
            totalSpent = fuelRecords.sumOf { it.totalCost },
            hasSecondTank = hasSecondTank,
            tankFuels = vehicle?.tankFuels ?: TankFuels(),
            tankStats = if (hasSecondTank) TankEconomy.stats(fuelEntries) else emptyList(),
            fuelCostPerMile = if (hasSecondTank) TankEconomy.costPerMile(fuelRecords) else null,
            unitSystem = unitSystem,
            economyUnit = array[10] as FuelEconomyUnit,
            currencySymbol = currency.symbol,
            isEvOrPhev = isEvOrPhev,
            isPureEv = isPureEv,
            chargingRecords = chargingRecords,
            chargingEntries = chargingEntries,
            averageWhPerMi = ChargingCalculator.averageWhPerMi(chargingEntries),
            averageKwhPer100Km = ChargingCalculator.averageKwhPer100Km(chargingEntries),
            averageMpge = ChargingCalculator.averageMpge(chargingEntries),
            totalChargingSpent = chargingRecords.sumOf { it.totalCost },
            batteryHealth = batteryHealth,
            odometerReadings = OdometerReading.fromRecords(maintenanceRecords, fuelRecords, chargingRecords),
            initialMileage = vehicle?.initialMileage,
            batteryVoltageTable = vehicle?.batteryVoltageTable.orEmpty(),
            fuelTripDistanceMode = fuelTripDistanceMode,
            gpsDistanceEnabled = gpsDistanceEnabled,
            gps = if (gpsDistanceEnabled) {
                GpsDistanceCalculator.summarize(fuelRecords, tripSpans, ZoneId.systemDefault(), hasSecondTank)
            } else {
                GpsFuelSummary()
            },
            tripSpans = tripSpans,
            isLoaded = true,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FuelUiState())

    /**
     * Issue #113 phase 2: what the fill-up sheet can do with a blank odometer at [date]. [editingId]
     * is the fill-up being edited (left out as its own predecessor); [tripRecording] = a GPS trip of
     * this vehicle is running.
     */
    fun gpsOdometerState(state: FuelUiState, date: Long, editingId: Long?, tripRecording: Boolean): GpsOdometerState {
        if (!state.gpsDistanceEnabled) return GpsOdometerState()
        val zone = ZoneId.systemDefault()
        // Every reading (fill-ups, charges, maintenance, check-ins) except the fill-up being edited.
        val readings = state.odometerReadings
            .filter { (editingId == null) || (it.fuelRecordId != editingId) }
            .map { OdometerBase(it.date, it.mileage) }
        return GpsOdometerState(
            enabled = true,
            estimate = GpsDistanceCalculator.estimateOdometer(readings, state.tripSpans, date, zone),
            hasEarlierReading = GpsDistanceCalculator.latestReadingBefore(readings, date, zone) != null,
            tripRecording = tripRecording,
        )
    }

    fun receiptFileFor(filename: String): File? = fuelRepository.imageFileFor(filename)

    fun saveRecord(
        record: FuelRecord,
        newPickedFiles: List<Uri> = emptyList(),
        removedAttachments: List<MaintenanceAttachment> = emptyList(),
    ) {
        appScope.launch {
            fuelRepository.saveRecord(record.copy(vehicleId = vehicleId), newPickedFiles, removedAttachments)
            CapturedPhotos.discard(context, newPickedFiles)
            WidgetRefresher.refresh(context)
            WorkScheduler.triggerImmediateReminderCheck(context)
            WorkScheduler.triggerImmediateLubeLoggerSync(context)
        }
    }

    /** Marks [record] as following a fill-up that was never logged, so its gap leaves the economy math. */
    fun markMissedFuelUp(record: FuelRecord) = saveRecord(record.copy(missedFuelUp = true))

    fun setFuelTripDistanceMode(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setFuelTripDistanceMode(enabled) }
    }

    fun deleteRecord(record: FuelRecord) {
        appScope.launch {
            fuelRepository.deleteRecord(record)
            WidgetRefresher.refresh(context)
            WorkScheduler.triggerImmediateReminderCheck(context)
            WorkScheduler.triggerImmediateLubeLoggerSync(context)
        }
    }

    fun saveChargingRecord(record: ChargingRecord) {
        viewModelScope.launch {
            chargingRepository.saveRecord(record.copy(vehicleId = vehicleId))
            WidgetRefresher.refresh(context)
            WorkScheduler.triggerImmediateReminderCheck(context)
            WorkScheduler.triggerImmediateLubeLoggerSync(context)
        }
    }

    fun saveBatteryVoltageTable(table: List<VoltagePoint>) {
        viewModelScope.launch { vehicleRepository.saveBatteryVoltageTable(vehicleId, table) }
    }

    fun deleteChargingRecord(record: ChargingRecord) {
        appScope.launch {
            chargingRepository.deleteRecord(record)
            WidgetRefresher.refresh(context)
            WorkScheduler.triggerImmediateReminderCheck(context)
            WorkScheduler.triggerImmediateLubeLoggerSync(context)
        }
    }

}

/** Brand/model names that are distinctive enough to match anywhere in make/model/trim. */
private val EV_SUBSTRINGS = listOf(
    "tesla", "rivian", "lucid", "polestar", "mach-e", "ioniq", "id.4", "phev", "plug-in", "electric",
)

/**
 * Short or common words that only mean "EV" as a whole word: matching them as substrings made
 * e.g. every Chevrolet ("ch-ev-rolet") or Range Rover Evoque look like a plug-in hybrid.
 */
private val EV_WORDS = setOf("ev", "ev6", "leaf", "bolt", "lightning")

/** Guesses whether a vehicle is an EV/PHEV from its specs, or failing that its make/model/trim. */
internal fun isVehicleEvByDetails(vehicle: Vehicle?, specs: VehicleSpecs?): Boolean {
    if (specs?.isEvOrPhev() == true) return true
    val text = listOfNotNull(vehicle?.make, vehicle?.model, vehicle?.trim).joinToString(" ").lowercase()
    if (EV_SUBSTRINGS.any { text.contains(it) }) return true
    val words = text.split(Regex("[^a-z0-9]+")).toSet()
    return words.any { it in EV_WORDS }
}
