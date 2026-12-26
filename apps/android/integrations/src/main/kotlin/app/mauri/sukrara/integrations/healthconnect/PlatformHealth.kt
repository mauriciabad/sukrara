// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
package app.mauri.sukrara.integrations.healthconnect

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.health.connect.HealthConnectException
import android.health.connect.HealthConnectManager
import android.health.connect.HealthPermissions
import android.health.connect.InsertRecordsResponse
import android.health.connect.datatypes.BloodGlucoseRecord
import android.health.connect.datatypes.Device
import android.health.connect.datatypes.MealType
import android.health.connect.datatypes.Metadata
import android.health.connect.datatypes.units.BloodGlucose
import android.os.Build
import android.os.OutcomeReceiver
import androidx.annotation.RequiresApi
import app.mauri.sukrara.designsystem.appInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import java.time.ZoneId
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [HealthStore] over the platform `android.health.connect` API (part of Android 14+, so no client library; before
 * it, [available] is false). Glucose only: Health Connect's platform API has no insulin record.
 */
class PlatformHealth(
    context: Context,
) : HealthStore {
    private val context = context.applicationContext

    @get:RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private val manager: HealthConnectManager? get() = context.getSystemService(HealthConnectManager::class.java)

    /** Before Android 14 Health Connect is an app of its own, which this API can't reach (#371). */
    override fun available(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && manager != null

    override fun granted(): Boolean = context.checkSelfPermission(PERMISSION) == PackageManager.PERMISSION_GRANTED

    override suspend fun insert(records: List<HcGlucose>) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) throw HealthWriteException(UNSUPPORTED)
        val hc = manager ?: throw HealthWriteException(UNSUPPORTED)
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

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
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
        /** `HealthConnectException.ERROR_UNSUPPORTED_OPERATION`, by value: the class isn't there before Android 14. */
        private const val UNSUPPORTED = 9

        /** Only a name, copied in by the compiler: an older Android just doesn't know it. */
        @SuppressLint("InlinedApi")
        const val PERMISSION = HealthPermissions.WRITE_BLOOD_GLUCOSE

        /** Health Connect's own factor (Jetpack's `milligramsPerDeciliter`). */
        private const val MGDL_PER_MMOL = 18.0

        /**
         * Where the person allows Sukrara again or sees what it can write, best first: Sukrara's own page in Health
         * Connect, Health Connect itself (Android 17 keeps the first for system apps), App info. Before Android 14 only the
         * last opens (the others are names it doesn't know).
         */
        @SuppressLint("InlinedApi")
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
