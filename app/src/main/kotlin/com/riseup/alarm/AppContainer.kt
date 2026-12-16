package com.riseup.alarm

import android.content.Context
import androidx.room.Room
import com.riseup.alarm.data.AlarmRepository
import com.riseup.alarm.data.RiseupDatabase
import com.riseup.alarm.data.SettingsStore
import com.riseup.alarm.data.riseupSettingsDataStore
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.diag.DevConfigStore
import com.riseup.alarm.diag.riseupDevConfigDataStore
import com.riseup.alarm.engine.AlarmMetaStore
import com.riseup.alarm.engine.AlarmRingingService
import com.riseup.alarm.engine.AlarmSchedulerPort
import com.riseup.alarm.engine.RealAlarmScheduler
import com.riseup.alarm.engine.RealReliabilityGate
import com.riseup.alarm.engine.RecoveryCoordinator
import com.riseup.alarm.engine.ReliabilityGate
import com.riseup.alarm.shield.ShieldCoordinator
import com.riseup.alarm.engine.riseupAlarmMetaDataStore
import com.riseup.alarm.reliability.AndroidReliabilitySignalReader
import com.riseup.alarm.reliability.ReliabilityChecker
import com.riseup.alarm.reliability.ReliabilityStore
import com.riseup.alarm.reliability.riseupReliabilityDataStore
import com.riseup.alarm.session.SessionRepository
import com.riseup.alarm.session.riseupSessionDataStore

object AppContainer {
    lateinit var db: RiseupDatabase
        private set

    lateinit var alarmRepository: AlarmRepository
        private set

    lateinit var settingsStore: SettingsStore
        private set

    lateinit var sessionRepository: SessionRepository
        private set

    lateinit var alarmMetaStore: AlarmMetaStore
        private set

    lateinit var realAlarmScheduler: RealAlarmScheduler
        private set

    lateinit var scheduler: AlarmSchedulerPort
        private set

    lateinit var reliabilityGate: ReliabilityGate
        private set

    lateinit var devConfigStore: DevConfigStore
        private set

    lateinit var reliabilityStore: ReliabilityStore
        private set

    lateinit var reliabilityChecker: ReliabilityChecker
        private set

    lateinit var recoveryCoordinator: RecoveryCoordinator
        private set
    lateinit var shieldCoordinator: ShieldCoordinator
        private set

    fun init(context: Context) {
        if (::db.isInitialized) return
        val appContext = context.applicationContext
        AppLog.init(appContext.filesDir)
        AppLog.log("I", "App", "app started")
        val database = Room.databaseBuilder(
            appContext,
            RiseupDatabase::class.java,
            RiseupDatabase.DATABASE_NAME,
        ).build()
        db = database
        alarmRepository = AlarmRepository(database.alarmDao())
        settingsStore = SettingsStore(appContext.riseupSettingsDataStore)
        sessionRepository = SessionRepository(appContext.riseupSessionDataStore)
        alarmMetaStore = AlarmMetaStore(appContext.riseupAlarmMetaDataStore)
        devConfigStore = DevConfigStore(appContext.riseupDevConfigDataStore)
        reliabilityStore = ReliabilityStore(appContext.riseupReliabilityDataStore)
        reliabilityChecker = ReliabilityChecker(
            signalReader = AndroidReliabilitySignalReader(appContext),
            reliabilityStore = reliabilityStore,
            alarmRepository = alarmRepository,
        )
        val realScheduler = RealAlarmScheduler(
            context = appContext,
            repository = alarmRepository,
        )
        realAlarmScheduler = realScheduler
        scheduler = realScheduler
        reliabilityGate = RealReliabilityGate(reliabilityChecker)
        recoveryCoordinator = RecoveryCoordinator(
            sessionRepository = sessionRepository,
            startRingingService = { alarmId -> AlarmRingingService.start(appContext, alarmId) },
        )
        shieldCoordinator = ShieldCoordinator()
    }
}
