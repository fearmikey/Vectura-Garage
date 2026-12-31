package com.fearmikey.garage.ui.dashboard

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.fearmikey.garage.data.fuel.FuelEconomyCalculator
import com.fearmikey.garage.data.fuel.FuelEconomyEntry
import com.fearmikey.garage.data.fuel.TankEconomy
import com.fearmikey.garage.data.local.CloudBackupPreferencesManager
import com.fearmikey.garage.data.local.entity.CustomDocument
import com.fearmikey.garage.data.local.entity.CustomMaintenanceRule
import com.fearmikey.garage.data.local.entity.FuelRecord
import com.fearmikey.garage.data.local.entity.IgnoredMaintenanceRule
import com.fearmikey.garage.data.local.entity.MaintenanceRecord
import com.fearmikey.garage.data.local.entity.SyncGarage
import com.fearmikey.garage.data.local.entity.Vehicle
import com.fearmikey.garage.data.sync.GarageSyncPreferences
import com.fearmikey.garage.data.local.entity.VehicleRegistrationInsurance
import com.fearmikey.garage.data.remote.lubelogger.LubeLoggerCredentialsManager
import com.fearmikey.garage.data.remote.lubelogger.LubeLoggerSyncStatus
import com.fearmikey.garage.data.repository.CustomDocumentRepository
import com.fearmikey.garage.data.repository.CustomMaintenanceRuleRepository
import com.fearmikey.garage.data.repository.FuelRepository
import com.fearmikey.garage.data.repository.ImageStorageManager
import com.fearmikey.garage.data.repository.MaintenanceRepository
import com.fearmikey.garage.data.repository.PreferencesRepository
import com.fearmikey.garage.data.repository.ReminderStatus
import com.fearmikey.garage.data.repository.VehicleRepository
import com.fearmikey.garage.data.repository.WebDavBackupRepository
import com.fearmikey.garage.data.schedule.DocumentExpirationEngine
import com.fearmikey.garage.data.schedule.MaintenanceScheduleEngine
import com.fearmikey.garage.data.schedule.toMaintenanceRule
import com.fearmikey.garage.notification.WorkScheduler
import com.fearmikey.garage.ui.components.OdometerReadings
import com.fearmikey.garage.ui.util.FuelEconomyUnit
import com.fearmikey.garage.ui.util.UnitSystem
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import javax.inject.Inject

data class VehicleListItem(
    val vehicle: Vehicle,
    val latestMileage: Double?,
    val imageFile: File? = null,
    val imageFiles: List<Pair<File, Float>> = emptyList(),
    /** Null for a vehicle with a second tank, whose averages are in [tankAverages]. */
    val avgMpg: Double? = null,
    /** Discussion #185: average mpg per tank that has one, for vehicles with a second tank. */
    val tankAverages: List<Pair<Int, Double>> = emptyList(),
    /** The tank [fuelEntries] belong to (the last one filled) on a vehicle with a second tank. */
    val chartTank: Int? = null,
    val overdueReminderCount: Int = 0,
    val upcomingReminderCount: Int = 0,
    val fuelEntries: List<FuelEconomyEntry> = emptyList(),
    /** The household the vehicle belongs to, null for this phone's own (Vectura-Garage-Server#105). */
    val household: SyncGarage? = null,
)

/** Which garages the vehicle list shows: all, the own one, or a household by its id on the server. */
object GarageFilter {
    const val ALL = -1L
    const val OWN = 0L

    /** The garages to offer: none with only the phone's own, so nothing changes for most people. */
    fun choices(households: List<SyncGarage>): List<SyncGarage> = households.filter { it.enabled }

    /** [filter] applied; a household that is gone shows everything again. */
    fun apply(items: List<VehicleListItem>, filter: Long, households: List<SyncGarage>): List<VehicleListItem> =
        if (filter == ALL || choices(households).none { filter == OWN || it.id == filter }) items
        else items.filter { it.vehicle.garageId == filter }
}

data class DriversLicenseState(
    val number: String = "",
    val state: String = "",
    val expiration: Long? = null,
    val notes: String = "",
    val imageFilenameFront: String? = null,
    val imageFilenameBack: String? = null,
) {
    val isEmpty: Boolean
        get() = (number.isBlank() && state.isBlank() && expiration == null && notes.isBlank() && imageFilenameFront == null && imageFilenameBack == null)
}

data class FleetSummary(
    val totalVehicles: Int = 0,
    val fleetAvgMpg: Double? = null,
    val totalOverdueReminders: Int = 0,
    val totalUpcomingReminders: Int = 0,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class DashboardViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    vehicleRepository: VehicleRepository,
    maintenanceRepository: MaintenanceRepository,
    fuelRepository: FuelRepository,
    customMaintenanceRuleRepository: CustomMaintenanceRuleRepository,
    private val imageStorageManager: ImageStorageManager,
    private val preferencesRepository: PreferencesRepository,
    private val lubeLoggerCredentialsManager: LubeLoggerCredentialsManager,
    private val webDavBackupRepository: WebDavBackupRepository,
    private val cloudBackupPreferencesManager: CloudBackupPreferencesManager,
    customDocumentRepository: CustomDocumentRepository? = null,
    private val garageSyncPreferences: GarageSyncPreferences? = null,
) : ViewModel() {

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    fun refreshSync() {
        viewModelScope.launch {
            if (_isRefreshing.value) return@launch
            _isRefreshing.value = true
            try {
                coroutineScope {
                    val lubeLoggerJob = launch {
                        if (lubeLoggerCredentialsManager.isConfigured() && lubeLoggerCredentialsManager.isSyncEnabled()) {
                            lubeLoggerCredentialsManager.markSyncStarted()
                            WorkScheduler.triggerManualLubeLoggerSync(context)
                            withTimeoutOrNull(20_000) {
                                lubeLoggerCredentialsManager.syncStatus()
                                    .filter { it !is LubeLoggerSyncStatus.Syncing }
                                    .first()
                            }
                        }
                    }

                    val webDavJob = launch {
                        if (cloudBackupPreferencesManager.cloudSyncEnabled.first()) {
                            webDavBackupRepository.syncNow()
                        }
                    }

                    val reminderJob = launch {
                        WorkScheduler.triggerImmediateReminderCheck(context)
                    }

                    joinAll(lubeLoggerJob, webDavJob, reminderJob)
                }
            } catch (_: Exception) {
            } finally {
                _isRefreshing.value = false
            }
        }
    }

    val unitSystem: StateFlow<UnitSystem> = preferencesRepository.unitSystem
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UnitSystem.IMPERIAL)

    val economyUnit: StateFlow<FuelEconomyUnit> = preferencesRepository.fuelEconomyUnit
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FuelEconomyUnit.MPG_US)

    val affiliateLinksEnabled: StateFlow<Boolean> = preferencesRepository.affiliateLinksEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)
        
    val showFuelTrendGraph: StateFlow<Boolean> = preferencesRepository.showFuelTrendGraph
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    val showFleetOverview: StateFlow<Boolean> = preferencesRepository.showFleetOverview
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    /** Household garages this account is in, for the filter and the names on the cards. */
    val households: StateFlow<List<SyncGarage>> = vehicleRepository.getHouseholds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Households that left this phone, to say so once. */
    val removedHouseholds: StateFlow<Set<String>> = (garageSyncPreferences?.settings?.map { it.removedHouseholds } ?: flowOf(emptySet()))
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    fun onRemovedHouseholdsSeen() {
        viewModelScope.launch { garageSyncPreferences?.clearRemovedHouseholds() }
    }

    val vehicles: StateFlow<List<VehicleListItem>> = vehicleRepository.getAllVehicles()
        .flatMapLatest { vehicles ->
            if (vehicles.isEmpty()) {
                flowOf(emptyList())
            } else {
                combine(
                    vehicles.map { vehicle ->
                        combine(
                            maintenanceRepository.getLatestMileageForVehicle(vehicle.id),
                            maintenanceRepository.getRecordsForVehicle(vehicle.id),
                            customMaintenanceRuleRepository.getRulesForVehicle(vehicle.id),
                            fuelRepository.getRecordsForVehicle(vehicle.id),
                            vehicleRepository.getRegistrationInsurance(vehicle.id),
                            maintenanceRepository.getIgnoredRulesForVehicle(vehicle.id),
                            preferencesRepository.maintenanceMileageWindow,
                            preferencesRepository.maintenanceDaysWindow,
                            customDocumentRepository?.getDocumentsForVehicle(vehicle.id) ?: flowOf(emptyList<CustomDocument>()),
                        ) { flows: Array<Any?> ->
                            val mileage = flows[0] as? Double
                            val maintenanceRecords = (flows[1] as? List<*>)?.filterIsInstance<MaintenanceRecord>() ?: emptyList()
                            val customRules = (flows[2] as? List<*>)?.filterIsInstance<CustomMaintenanceRule>() ?: emptyList()
                            val fuelRecords = (flows[3] as? List<*>)?.filterIsInstance<FuelRecord>() ?: emptyList()
                            val regIns = flows[4] as? VehicleRegistrationInsurance
                            val ignoredRules = (flows[5] as? List<*>)?.filterIsInstance<IgnoredMaintenanceRule>() ?: emptyList()
                            val upcomingWindowMiles = flows[6] as? Int ?: 500
                            val upcomingWindowDays = flows[7] as? Int ?: 10
                            val customDocuments = (flows[8] as? List<*>)?.filterIsInstance<CustomDocument>() ?: emptyList()

                            val allFuelEntries = FuelEconomyCalculator.entriesFor(fuelRecords, vehicle.hasSecondTank)
                            // Two fuels have no common economy: the card lists each tank's average
                            // and charts the tank filled last.
                            val tankStats = if (vehicle.hasSecondTank) TankEconomy.stats(allFuelEntries) else emptyList()
                            val chartTank = if (vehicle.hasSecondTank) TankEconomy.lastUsedTank(fuelRecords) else null
                            val fuelEntries = if (chartTank == null) allFuelEntries else tankStats.first { it.tank == chartTank }.entries
                            val avgMpg = FuelEconomyCalculator.averageMpg(fuelEntries).takeUnless { vehicle.hasSecondTank }

                            val suggestions = MaintenanceScheduleEngine.suggestionsFor(
                                vehicle = vehicle,
                                latestMileage = mileage,
                                records = maintenanceRecords,
                                customRules = customRules.map { it.toMaintenanceRule() },
                                ignoredTaskNames = ignoredRules.map { it.taskName }.toSet(),
                                upcomingWindowMiles = upcomingWindowMiles,
                                upcomingWindowDays = upcomingWindowDays,
                            )

                            val docReminders = DocumentExpirationEngine.checkAll(
                                record = regIns,
                                customDocuments = customDocuments,
                                upcomingWindowDays = upcomingWindowDays,
                            )

                            val overdueCount = suggestions.count { it.status == ReminderStatus.OVERDUE } +
                                docReminders.count { it.status == ReminderStatus.OVERDUE }
                            val upcomingCount = suggestions.count { it.status == ReminderStatus.UPCOMING } +
                                docReminders.count { it.status == ReminderStatus.UPCOMING }

                            val imageFiles = vehicle.photos.mapNotNull { photo ->
                                val file = imageStorageManager.imageFile(photo.uri)
                                if (file.exists()) Pair(file, photo.offsetY) else null
                            }

                            VehicleListItem(
                                vehicle = vehicle,
                                // No records yet: show the initial mileage instead of "No mileage".
                                latestMileage = OdometerReadings.knownMileage(mileage, vehicle.initialMileage),
                                imageFile = imageFiles.firstOrNull()?.first,
                                imageFiles = imageFiles,
                                avgMpg = avgMpg,
                                tankAverages = tankStats.mapNotNull { stats -> stats.averageMpg?.let { stats.tank to it } },
                                chartTank = chartTank,
                                overdueReminderCount = overdueCount,
                                upcomingReminderCount = upcomingCount,
                                fuelEntries = fuelEntries,
                            )
                        }
                    }
                ) { items -> items.toList() }
            }
        }
        .combine(vehicleRepository.getHouseholds()) { items, households ->
            val byId = households.associateBy { it.id }
            items.map { it.copy(household = byId[it.vehicle.garageId]) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val fleetSummary: StateFlow<FleetSummary> = vehicles
        .map { items ->
            if (items.isEmpty()) {
                FleetSummary()
            } else {
                // A tank's miles include those driven on the other fuel, so two-tank vehicles would
                // skew the fleet average.
                val allEntries = items.filterNot { it.vehicle.hasSecondTank }.flatMap { it.fuelEntries }
                FleetSummary(
                    totalVehicles = items.size,
                    fleetAvgMpg = FuelEconomyCalculator.averageMpg(allEntries),
                    totalOverdueReminders = items.sumOf { it.overdueReminderCount },
                    totalUpcomingReminders = items.sumOf { it.upcomingReminderCount },
                )
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FleetSummary())

    val driversLicenseState: StateFlow<DriversLicenseState> = combine(
        preferencesRepository.driversLicenseNumber,
        preferencesRepository.driversLicenseState,
        preferencesRepository.driversLicenseExpiration,
        preferencesRepository.driversLicenseNotes,
        preferencesRepository.driversLicenseImageFront,
        preferencesRepository.driversLicenseImageBack,
    ) { flows: Array<Any?> ->
        val num = flows[0] as? String
        val state = flows[1] as? String
        val exp = flows[2] as? Long
        val notes = flows[3] as? String
        val front = flows[4] as? String
        val back = flows[5] as? String

        DriversLicenseState(
            number = num.orEmpty(),
            state = state.orEmpty(),
            expiration = exp,
            notes = notes.orEmpty(),
            imageFilenameFront = front,
            imageFilenameBack = back,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), DriversLicenseState())

    fun imageFileFor(filename: String): File = imageStorageManager.imageFile(filename)

    fun onSaveDriversLicense(
        number: String,
        state: String,
        expiration: Long?,
        notes: String,
        pickedFrontUri: Uri?,
        pickedBackUri: Uri?,
        existingFrontFilename: String?,
        existingBackFilename: String?,
    ) {
        viewModelScope.launch {
            val finalFrontFilename = when {
                pickedFrontUri != null -> {
                    try {
                        imageStorageManager.copyPickedImageToInternalStorage(pickedFrontUri)
                    } catch (_: Exception) {
                        existingFrontFilename
                    }
                }
                else -> existingFrontFilename
            }

            val finalBackFilename = when {
                pickedBackUri != null -> {
                    try {
                        imageStorageManager.copyPickedImageToInternalStorage(pickedBackUri)
                    } catch (_: Exception) {
                        existingBackFilename
                    }
                }
                else -> existingBackFilename
            }

            preferencesRepository.setDriversLicense(
                number = number.trim().takeIf { it.isNotBlank() },
                state = state.trim().takeIf { it.isNotBlank() },
                expiration = expiration,
                notes = notes.trim().takeIf { it.isNotBlank() },
                imageFront = finalFrontFilename,
                imageBack = finalBackFilename,
            )
            try {
                WorkScheduler.triggerImmediateReminderCheck(context)
            } catch (_: Exception) {}
        }
    }

    fun onDeleteDriversLicense() {
        viewModelScope.launch {
            preferencesRepository.setDriversLicense(null, null, null, null, null, null)
            try {
                WorkScheduler.triggerImmediateReminderCheck(context)
            } catch (_: Exception) {}
        }
    }
}

