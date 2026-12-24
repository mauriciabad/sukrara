// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.HealthPermissions
import android.health.connect.InsertRecordsResponse
import android.health.connect.ReadRecordsRequestUsingFilters
import android.health.connect.ReadRecordsResponse
import android.health.connect.TimeInstantRangeFilter
import android.health.connect.datatypes.BloodGlucoseRecord
import android.health.connect.datatypes.DataOrigin
import android.health.connect.datatypes.Device
import android.health.connect.datatypes.MealType
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.units.BloodGlucose
import android.os.OutcomeReceiver
import app.mauri.sukrara.designsystem.appInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [HealthStore] and [HealthReader] over the platform `android.health.connect` API (part of Android 14+, so no client
 * library on minSdk 36). Glucose only: Health Connect's platform API has no insulin record.
 */
class PlatformHealth(
    context: Context,
) : HealthStore,
    HealthReader {
    private val context = context.applicationContext
    private val manager: HealthConnectManager? get() = context.getSystemService(HealthConnectManager::class.java)

    override fun available(): Boolean = manager != null

    override fun granted(): Boolean = allowed(PERMISSION)

    private fun allowed(permission: String) = context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    override fun permissions() =
        HcPermissions(
            available = available(),
            write = allowed(PERMISSION),
            read = allowed(READ),
            history = allowed(READ_HISTORY),
        )

    override fun inFront(): Boolean {
        val me = ActivityManager.RunningAppProcessInfo()
        ActivityManager.getMyMemoryState(me)
        return me.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE
    }

    override suspend fun page(
        app: String?,
        from: Instant?,
        until: Instant?,
        after: Long?,
    ): HcPage {
        val hc = manager ?: throw HealthReadException(HealthConnectException.ERROR_UNSUPPORTED_OPERATION)
        val request =
            ReadRecordsRequestUsingFilters
                .Builder(BloodGlucoseRecord::class.java)
                .setPageSize(PAGE)
                .apply {
                    app?.let { addDataOrigins(DataOrigin.Builder().setPackageName(it).build()) }
                    if (from != null || until != null) {
                        setTimeRangeFilter(
                            TimeInstantRangeFilter
                                .Builder()
                                .apply {
                                    from?.let(::setStartTime)
                                    until?.let(::setEndTime)
                                }.build(),
                        )
                    }
                    // the token carries the order: both together are refused
                    if (after == null) setAscending(false) else setPageToken(after)
                }.build()
        return suspendCancellableCoroutine { cont ->
            hc.readRecords(
                request,
                Runnable::run,
                object : OutcomeReceiver<ReadRecordsResponse<BloodGlucoseRecord>, HealthConnectException> {
                    override fun onResult(result: ReadRecordsResponse<BloodGlucoseRecord>) {
                        cont.resume(HcPage(result.records.map(::read), result.nextPageToken.takeIf { it != NO_PAGE }))
                    }

                    override fun onError(error: HealthConnectException) {
                        cont.resumeWithException(HealthReadException(error.errorCode))
                    }
                },
            )
        }
    }

    private fun read(r: BloodGlucoseRecord) =
        HcRecord(
            r.time,
            r.metadata.dataOrigin.packageName
                .orEmpty(),
            r.level.inMillimolesPerLiter,
            r.specimenSource,
            r.metadata.recordingMethod,
        )

    override suspend fun insert(records: List<HcGlucose>) {
        val hc = manager ?: throw HealthWriteException(HealthConnectException.ERROR_UNSUPPORTED_OPERATION)
        suspendCancellableCoroutine { cont ->
            hc.insertRecords(
                records.map(::record),
                Runnable::run,
                object : OutcomeReceiver<InsertRecordsResponse, HealthConnectException> {
                    override fun onResult(result: InsertRecordsResponse) {
                        cont.resume(Unit)
                    }

                    override fun onError(error: HealthConnectException) {
                        cont.resumeWithException(HealthWriteException(error.errorCode))
                    }
                },
            )
        }
    }

    private fun record(g: HcGlucose): BloodGlucoseRecord {
        val device =
            Device
                .Builder()
                // Health Connect has no CGM device type
                .setType(Device.DEVICE_TYPE_UNKNOWN)
                .apply {
                    g.manufacturer?.let(::setManufacturer)
                    g.model?.let(::setModel)
                }.build()
        val meta =
            Metadata
                .Builder()
                .setDevice(device)
                .setRecordingMethod(Metadata.RECORDING_METHOD_AUTOMATICALLY_RECORDED)
                .setClientRecordId(g.clientId)
                .setClientRecordVersion(g.version)
                .build()
        return BloodGlucoseRecord
            .Builder(
                meta,
                g.t,
                BloodGlucoseRecord.SpecimenSource.SPECIMEN_SOURCE_INTERSTITIAL_FLUID,
                BloodGlucose.fromMillimolesPerLiter(g.mgdl / MGDL_PER_MMOL),
                BloodGlucoseRecord.RelationToMealType.RELATION_TO_MEAL_UNKNOWN,
                MealType.MEAL_TYPE_UNKNOWN,
            ).setZoneOffset(ZoneId.systemDefault().rules.getOffset(g.t))
            .build()
    }

    companion object {
        const val PERMISSION = HealthPermissions.WRITE_BLOOD_GLUCOSE

        /** Other apps' glucose, for Import history; Google Play's version declares neither (docs/57 Q1). */
        const val READ = HealthPermissions.READ_BLOOD_GLUCOSE

        /** *Access past data*: more than 30 days before the first permission. */
        const val READ_HISTORY = HealthPermissions.READ_HEALTH_DATA_HISTORY

        /** Records a read, the most Health Connect gives. */
        private const val PAGE = 5_000

        /** `ReadRecordsResponse.getNextPageToken` after the last page. */
        private const val NO_PAGE = -1L

        /** Health Connect's own factor (Jetpack's `milligramsPerDeciliter`). */
        private const val MGDL_PER_MMOL = 18.0

        /**
         * Where the person allows Sukrara again or sees what it can write, best first: Sukrara's own page in Health
         * Connect, Health Connect itself (Android 17 keeps the first for system apps), App info.
         */
        fun managePages(context: Context): Array<Intent> =
            arrayOf(
                Intent(HealthConnectManager.ACTION_MANAGE_HEALTH_PERMISSIONS)
                    .putExtra(Intent.EXTRA_PACKAGE_NAME, context.packageName)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                context.appInfo(),
            )

        /** Health Connect's first page (Android 14+; `HealthConnectClient.ACTION_HEALTH_CONNECT_SETTINGS`). */
        private const val HOME = "android.health.connect.action.HEALTH_HOME_SETTINGS"
    }
}
