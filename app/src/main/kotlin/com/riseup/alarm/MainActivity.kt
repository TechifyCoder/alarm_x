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
import com.riseup.alarm.engine.EXTRA_FROM_ALARM
import com.riseup.alarm.engine.shouldKeepRinging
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
      updateLockScreenState(active = true)
    }

    lifecycleScope.launch {
      repeatOnLifecycle(Lifecycle.State.STARTED) {
        AppContainer.sessionRepository.session.collect { session ->
          updateLockScreenState(active = shouldKeepRinging(session.state))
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
      updateLockScreenState(active = true)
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
      val showOverLock = shouldKeepRinging(session.state) ||
        intent?.getBooleanExtra(EXTRA_FROM_ALARM, false) == true
      updateLockScreenState(active = showOverLock)
    }
  }

  private fun updateLockScreenState(active: Boolean) {
    ringingOrMissionActive = active
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
      setShowWhenLocked(active)
      setTurnScreenOn(active)
      if (active) {
        val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        runCatching { keyguardManager.requestDismissKeyguard(this, null) }
      }
    } else {
      @Suppress("DEPRECATION")
      if (active) {
        window.addFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
        )
      } else {
        window.clearFlags(
          WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
            WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
            WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD,
        )
      }
    }

    if (active) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    } else {
      window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }
}
