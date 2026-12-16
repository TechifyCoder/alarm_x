package com.riseup.alarm.reliability

import android.content.ActivityNotFoundException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.data.AlarmDao
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.engine.RealReliabilityGate
import java.io.File
import java.nio.file.Files
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReliabilityCheckerTest {

    @Test
    fun scoreTable_allOk_oneCriticalMissingOf9_andExactLabelBoundaries() {
        val allOk = evaluateReliability(
            ReliabilitySystemSignals(
                sdkInt = 35,
                hasPostNotificationsPermission = true,
                canScheduleExactAlarms = true,
                hasUseExactAlarmPermission = true,
                canUseFullScreenIntent = true,
                isIgnoringBatteryOptimizations = true,
                autostartConfirmed = true,
                hasRunningMission = false,
                hasActivityRecognitionPermission = true,
            ),
        )
        assertEquals(9, allOk.score.totalWeight)
        assertEquals(100, allOk.score.percent)
        assertEquals(ReliabilityLabel.ROCK_SOLID, allOk.score.label)
        assertFalse(allOk.hasCriticalMissing)

        // One critical missing out of total weight 9 -> 7/9 = 78 ("OK")
        val oneCriticalMissing = evaluateReliability(
            ReliabilitySystemSignals(
                sdkInt = 35,
                hasPostNotificationsPermission = true,
                canScheduleExactAlarms = true,
                hasUseExactAlarmPermission = true,
                canUseFullScreenIntent = false,
                isIgnoringBatteryOptimizations = true,
                autostartConfirmed = true,
                hasRunningMission = false,
                hasActivityRecognitionPermission = true,
            ),
        )
        assertEquals(9, oneCriticalMissing.score.totalWeight)
        assertEquals(7, oneCriticalMissing.score.earnedWeight)
        assertEquals(78, oneCriticalMissing.score.percent)
        assertEquals(ReliabilityLabel.OK, oneCriticalMissing.score.label)
        assertTrue(oneCriticalMissing.hasCriticalMissing)

        assertEquals(ReliabilityLabel.FRAGILE, reliabilityLabelForPercent(59))
        assertEquals(ReliabilityLabel.OK, reliabilityLabelForPercent(60))
        assertEquals(ReliabilityLabel.OK, reliabilityLabelForPercent(89))
        assertEquals(ReliabilityLabel.ROCK_SOLID, reliabilityLabelForPercent(90))
    }

    @Test
    fun oemGuidance_matchesKnownBrandsAndUnknownFallsBackToOthers_andMissingIntentFallsBackSafely() {
        assertEquals(OemFamily.XIAOMI, resolveOemGuidance("Xiaomi").family)
        assertEquals(OemFamily.XIAOMI, resolveOemGuidance("REDMI").family)
        assertEquals(OemFamily.XIAOMI, resolveOemGuidance("poco").family)
        assertEquals(OemFamily.OPPO, resolveOemGuidance("OnePlus").family)
        assertEquals(OemFamily.OPPO, resolveOemGuidance("realme").family)
        assertEquals(OemFamily.VIVO, resolveOemGuidance("iQOO").family)
        assertEquals(OemFamily.SAMSUNG, resolveOemGuidance("samsung").family)
        assertEquals(OemFamily.HUAWEI, resolveOemGuidance("HONOR").family)

        val unknown = resolveOemGuidance("Fairphone")
        assertEquals(OemFamily.OTHERS, unknown.family)
        assertEquals("Fairphone", unknown.displayBrand)
        assertEquals(
            "Open Settings > Apps > Riseup > Battery and allow background activity. Turn on Autostart if your phone has it.",
            unknown.stepsText,
        )

        // Missing OEM intents throw ActivityNotFoundException -> falls back to app details cleanly.
        val attemptedActions = mutableListOf<String>()
        val oemTargets = autostartComponentTargetsForFamily(OemFamily.XIAOMI)
        assertTrue(oemTargets.isNotEmpty())
        val launched = launchTargetsWithFallback(
            targets = oemTargets,
            starter = { target ->
                attemptedActions += "oem:${target.packageName}"
                throw ActivityNotFoundException("Not found")
            },
            fallbackAppDetails = {
                attemptedActions += "fallback:app_details"
            },
            logWarn = {},
        )
        assertTrue(launched)
        assertTrue(attemptedActions.any { it.startsWith("oem:") })
        assertTrue(attemptedActions.contains("fallback:app_details"))
    }

    @Test
    fun permissionPermanentDenialOpensAppDetails_andApi26To35MatrixRunsWithoutCrash() {
        assertEquals(
            FixPermissionFlowAction.REQUEST_RUNTIME_PERMISSION,
            decideFixPermissionAction(hasAskedOnce = false, shouldShowRationale = false),
        )
        assertEquals(
            FixPermissionFlowAction.OPEN_APP_DETAILS,
            decideFixPermissionAction(hasAskedOnce = true, shouldShowRationale = false),
        )
        assertEquals(
            FixPermissionFlowAction.OPEN_APP_DETAILS,
            decideFixPermissionAction(
                hasAskedOnce = false,
                shouldShowRationale = false,
                isPermanentlyDeniedAfterResult = true,
            ),
        )

        // API 26 to 35 matrix prints cleanly and enforces API-gated OK checks.
        for (api in 26..35) {
            val missingSignals = ReliabilitySystemSignals(
                sdkInt = api,
                hasPostNotificationsPermission = false,
                canScheduleExactAlarms = false,
                hasUseExactAlarmPermission = false,
                canUseFullScreenIntent = false,
                isIgnoringBatteryOptimizations = false,
                autostartConfirmed = false,
                hasRunningMission = true,
                hasActivityRecognitionPermission = false,
            )
            val snap = evaluateReliability(missingSignals)
            val summary = snap.items.joinToString(", ") { "${it.id}=${it.status}" }
            println("API $api: score=${snap.score.percent}% (${snap.score.label}) -> $summary")

            val notif = snap.items.first { it.id == "notifications" }.status
            val exact = snap.items.first { it.id == "exact_alarm" }.status
            val fullScreen = snap.items.first { it.id == "full_screen" }.status
            val activity = snap.items.first { it.id == "activity" }.status

            assertEquals(if (api < 33) ReliabilityStatus.OK else ReliabilityStatus.MISSING, notif)
            assertEquals(if (api < 31) ReliabilityStatus.OK else ReliabilityStatus.MISSING, exact)
            assertEquals(if (api < 34) ReliabilityStatus.OK else ReliabilityStatus.MISSING, fullScreen)
            assertEquals(if (api < 29) ReliabilityStatus.OK else ReliabilityStatus.MISSING, activity)
        }
    }

    @Test
    fun bannerDismissedToday_returnsTomorrow_andReliabilityGateSaveAnywayWorks() = runTest {
        val dir = Files.createTempDirectory("riseup_rel").toFile()
        try {
            val store = ReliabilityStore(
                PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { File(dir, "rel.preferences_pb") },
                ),
            )
            val utc = ZoneId.of("UTC")
            val todayMs = Instant.parse("2026-12-16T10:00:00Z").toEpochMilli()
            val tomorrowMs = Instant.parse("2026-12-17T00:01:00Z").toEpochMilli()
            val today = formatLocalDateYyyyMmDd(todayMs, utc)
            val tomorrow = formatLocalDateYyyyMmDd(tomorrowMs, utc)

            store.dismissBannerForDate(today)
            val savedDismiss = store.current().bannerDismissedLocalDate
            val fragileScore = ReliabilityScore(percent = 50, label = ReliabilityLabel.FRAGILE, earnedWeight = 4, totalWeight = 9)

            assertFalse(
                shouldShowReliabilityBanner(
                    score = fragileScore,
                    hasCriticalMissing = true,
                    dismissedLocalDate = savedDismiss,
                    todayLocalDate = today,
                ),
            )
            assertTrue(
                shouldShowReliabilityBanner(
                    score = fragileScore,
                    hasCriticalMissing = true,
                    dismissedLocalDate = savedDismiss,
                    todayLocalDate = tomorrow,
                ),
            )

            // Gate blocks when critical item missing; bypassOnce ("Save anyway") permits once.
            val missingSignals = ReliabilitySignalReader { autostart, _ ->
                ReliabilitySystemSignals(
                    sdkInt = 35,
                    hasPostNotificationsPermission = false,
                    canScheduleExactAlarms = true,
                    hasUseExactAlarmPermission = true,
                    canUseFullScreenIntent = true,
                    isIgnoringBatteryOptimizations = true,
                    autostartConfirmed = autostart,
                    hasRunningMission = false,
                    hasActivityRecognitionPermission = true,
                )
            }
            val checker = ReliabilityChecker(
                signalReader = missingSignals,
                reliabilityStore = store,
                alarmRepository = AlarmRepository(EmptyRelAlarmDao()),
            )
            val gate = RealReliabilityGate(checker)

            assertFalse(gate.canSave())
            gate.bypassOnce()
            assertTrue(gate.canSave())
            assertFalse(gate.canSave())

            // Autostart manual confirmation upgrades autostart -> OK cleanly.
            store.setAutostartConfirmed(true)
            val checkedAfterManual = checker.check()
            assertEquals(
                ReliabilityStatus.OK,
                checkedAfterManual.items.first { it.id == "autostart" }.status,
            )
        } finally {
            dir.deleteRecursively()
        }
    }
}

private class EmptyRelAlarmDao : AlarmDao {
    private val data = MutableStateFlow<List<Alarm>>(emptyList())
    override fun observeAll(): Flow<List<Alarm>> = data.map { it }
    override suspend fun getById(id: Long): Alarm? = null
    override suspend fun insert(alarm: Alarm): Long = 1L
    override suspend fun update(alarm: Alarm) = Unit
    override suspend fun deleteById(id: Long) = Unit
    override suspend fun setEnabled(id: Long, enabled: Boolean) = Unit
}
