package com.riseup.alarm

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.riseup.alarm.engine.AlarmRingingService
import com.riseup.alarm.engine.EXTRA_FROM_ALARM
import com.riseup.alarm.engine.EXTRA_FROM_TL_START
import com.riseup.alarm.engine.EXTRA_FROM_WAKE_CHECK
import com.riseup.alarm.engine.EXTRA_OPEN_TURN_OFF_SHEET
import com.riseup.alarm.engine.WakeWaitUiActionBus
import com.riseup.alarm.engine.shouldKeepRinging
import com.riseup.alarm.session.SessionState
import com.riseup.alarm.timelapse.EXTRA_OPEN_STUDY_STAND
import com.riseup.alarm.timelapse.EXTRA_OPEN_TIMELAPSE_ENCODE
import com.riseup.alarm.timelapse.EXTRA_SESSION_ID
import com.riseup.alarm.timelapse.TimelapseEncodeRuntime
import com.riseup.alarm.timelapse.TimelapseRuntime
import com.riseup.alarm.ui.navigation.RiseupNavigation
import com.riseup.alarm.ui.theme.RiseupTheme
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
  @Volatile
  private var ringingOrMissionActive = false

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    AppContainer.init(applicationContext)

    if (intent?.getBooleanExtra(EXTRA_FROM_ALARM, false) == true) {
      updateLockScreenState(ringingActive = true, wakeScreenSilently = false)
    } else if (intent?.getBooleanExtra(EXTRA_FROM_WAKE_CHECK, false) == true ||
      intent?.getBooleanExtra(EXTRA_FROM_TL_START, false) == true
    ) {
      updateLockScreenState(ringingActive = false, wakeScreenSilently = true)
    }
    if (intent?.getBooleanExtra(EXTRA_OPEN_TURN_OFF_SHEET, false) == true) {
      WakeWaitUiActionBus.requestOpenTurnOffSheet()
    }
    if (intent?.getBooleanExtra(EXTRA_OPEN_STUDY_STAND, false) == true) {
      TimelapseRuntime.requestOpenStudyStand()
    }
    if (intent?.getBooleanExtra(EXTRA_OPEN_TIMELAPSE_ENCODE, false) == true) {
      val sid = intent.getStringExtra(EXTRA_SESSION_ID)
      if (!sid.isNullOrBlank()) {
        TimelapseEncodeRuntime.begin(sid)
      }
    }

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        AppContainer.sessionRepository.session.collect { session ->
          val ringing = shouldKeepRinging(session.state)
          val wakeScreen = session.state == SessionState.WAKE_CHECK ||
            session.state == SessionState.TL_START
          updateLockScreenState(ringingActive = ringing, wakeScreenSilently = wakeScreen)
          if (session.state == SessionState.WAKE_WAIT || session.state == SessionState.WAKE_CHECK) {
            stopRingingServiceIfRunning()
          }
        }
      }
    }

    refreshSessionState()
    enableEdgeToEdge()
    setContent {
      val reduceMotionFlow = remember {
        AppContainer.settingsStore.settings
          .map { it.reduceMotion }
          .distinctUntilChanged()
      }
      val reduceMotion by reduceMotionFlow.collectAsStateWithLifecycle(initialValue = false)
      RiseupTheme(reduceMotion = reduceMotion) {
        Surface(
          modifier = Modifier.fillMaxSize(),
          color = MaterialTheme.colorScheme.background,
        ) {
          RiseupNavigation()
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    if (intent.getBooleanExtra(EXTRA_FROM_ALARM, false)) {
      updateLockScreenState(ringingActive = true, wakeScreenSilently = false)
    } else if (intent.getBooleanExtra(EXTRA_FROM_WAKE_CHECK, false) ||
      intent.getBooleanExtra(EXTRA_FROM_TL_START, false)
    ) {
      updateLockScreenState(ringingActive = false, wakeScreenSilently = true)
    }
    if (intent.getBooleanExtra(EXTRA_OPEN_TURN_OFF_SHEET, false)) {
      WakeWaitUiActionBus.requestOpenTurnOffSheet()
    }
    if (intent.getBooleanExtra(EXTRA_OPEN_STUDY_STAND, false)) {
      TimelapseRuntime.requestOpenStudyStand()
    }
    if (intent.getBooleanExtra(EXTRA_OPEN_TIMELAPSE_ENCODE, false)) {
      val sid = intent.getStringExtra(EXTRA_SESSION_ID)
      if (!sid.isNullOrBlank()) {
        TimelapseEncodeRuntime.begin(sid)
      }
    }
    refreshSessionState()
  }

  override fun onResume() {
    super.onResume()
    refreshSessionState()
  }

  override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
    if (ringingOrMissionActive) {
      when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP,
        KeyEvent.KEYCODE_VOLUME_DOWN,
        KeyEvent.KEYCODE_VOLUME_MUTE,
        -> return true
      }
    }
    return super.onKeyDown(keyCode, event)
  }

  private fun refreshSessionState() {
    lifecycleScope.launch {
      val session = AppContainer.sessionRepository.refresh()
      AppContainer.recoveryCoordinator.recoverForSession(session)
      if (session.state == SessionState.WAKE_WAIT || session.state == SessionState.WAKE_CHECK) {
        stopRingingServiceIfRunning()
      }
      val ringingActive = shouldKeepRinging(session.state) ||
        intent?.getBooleanExtra(EXTRA_FROM_ALARM, false) == true
      val wakeScreenSilently = session.state == SessionState.WAKE_CHECK ||
        session.state == SessionState.TL_START ||
        intent?.getBooleanExtra(EXTRA_FROM_WAKE_CHECK, false) == true ||
        intent?.getBooleanExtra(EXTRA_FROM_TL_START, false) == true
      updateLockScreenState(ringingActive = ringingActive, wakeScreenSilently = wakeScreenSilently)
    }
  }

  private fun stopRingingServiceIfRunning() {
    if (AlarmRingingService.isRunning) {
      runCatching { stopService(Intent(this, AlarmRingingService::class.java)) }
    }
  }

  private fun updateLockScreenState(
    ringingActive: Boolean,
    wakeScreenSilently: Boolean,
  ) {
    ringingOrMissionActive = ringingActive
    val showOverLock = ringingActive || wakeScreenSilently
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(showOverLock)
      setTurnScreenOn(showOverLock)
      if (ringingActive) {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        runCatching { keyguardManager.requestDismissKeyguard(this, null) }
      }
    } else {
      @Suppress("DEPRECATION")
      if (showOverLock) {
        window.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            if (ringingActive) WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD else 0,
        )
      } else {
        window.clearFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
        )
      }
    }

    if (showOverLock) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }
}
