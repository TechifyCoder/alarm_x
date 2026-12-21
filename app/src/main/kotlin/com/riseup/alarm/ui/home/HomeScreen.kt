package com.riseup.alarm.ui.home

import android.text.format.DateFormat
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.riseup.alarm.AppContainer
import com.riseup.alarm.R
import com.riseup.alarm.data.Alarm
import com.riseup.alarm.diag.AppLog
import com.riseup.alarm.reliability.ReliabilityLabel
import com.riseup.alarm.reliability.ReliabilityPrefs
import com.riseup.alarm.reliability.ReliabilitySnapshot
import com.riseup.alarm.reliability.formatLocalDateYyyyMmDd
import com.riseup.alarm.reliability.shouldShowReliabilityBanner
import com.riseup.alarm.ui.icons.PlusOutlineIcon
import com.riseup.alarm.ui.icons.TrashOutlineIcon
import com.riseup.alarm.ui.settings.ReliabilityGateDialog
import com.riseup.alarm.ui.setup.buildSetupSteps
import com.riseup.alarm.ui.setup.countRemainingSetupSteps
import com.riseup.alarm.ui.setup.readSetupWizardSignals
import com.riseup.alarm.ui.theme.RiseupSpacing
import com.riseup.alarm.ui.theme.RiseupThemeTokens
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private const val UNDO_SNACKBAR_DURATION_MS = 5_000L

@Composable
fun HomeScreen(
    onAddAlarm: () -> Unit,
    onEditAlarm: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onOpenReliability: () -> Unit = {},
    onOpenSetupWizard: (startAtFirstMissingCritical: Boolean) -> Unit = { onOpenReliability() },
    viewModel: HomeViewModel = viewModel(
        factory = HomeViewModel.factory(
            repository = AppContainer.alarmRepository,
            scheduler = AppContainer.scheduler,
        ),
    ),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val reliabilityPrefs by AppContainer.reliabilityStore.prefs.collectAsStateWithLifecycle(
        initialValue = ReliabilityPrefs(),
    )
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val deletedMessage = stringResource(R.string.alarm_deleted)
    val lockedMessage = stringResource(R.string.alarm_locked_snackbar)
    val undoLabel = stringResource(R.string.action_undo)

    var reliabilityNonce by remember { mutableIntStateOf(0) }
    var lockSnapNonce by remember { mutableIntStateOf(0) }
    var reliabilitySnapshot by remember { mutableStateOf<ReliabilitySnapshot?>(null) }
    var remainingSetupSteps by remember { mutableIntStateOf(0) }
    var pendingEnableAlarmId by rememberSaveable { mutableStateOf<Long?>(null) }

    LaunchedEffect(
        reliabilityNonce,
        reliabilityPrefs.autostartConfirmed,
        reliabilityPrefs.dndConfirmed,
    ) {
        reliabilitySnapshot = AppContainer.reliabilityChecker.check()
        val setupSignals = readSetupWizardSignals(
            signalReader = AppContainer.reliabilitySignalReader,
            reliabilityStore = AppContainer.reliabilityStore,
            alarmRepository = AppContainer.alarmRepository,
        )
        remainingSetupSteps = countRemainingSetupSteps(buildSetupSteps(setupSignals))
    }

    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setStarted(true)
                Lifecycle.Event.ON_RESUME -> reliabilityNonce += 1
                Lifecycle.Event.ON_STOP -> viewModel.setStarted(false)
                else -> Unit
            }
        }
        viewModel.setStarted(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setStarted(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val todayDate = formatLocalDateYyyyMmDd()
    val bannerRemainingCount = if (
        remainingSetupSteps > 0 &&
        reliabilityPrefs.bannerDismissedLocalDate != todayDate
    ) {
        remainingSetupSteps
    } else {
        null
    }

    ReliabilityGateDialog(
        visible = pendingEnableAlarmId != null,
        onFixNow = {
            pendingEnableAlarmId = null
            onOpenSetupWizard(true)
        },
        onSaveAnyway = {
            val targetId = pendingEnableAlarmId
            pendingEnableAlarmId = null
            AppLog.log("E", "ReliabilityGate", "E_GATE_OVERRIDE")
            if (targetId != null) {
                viewModel.toggleAlarm(targetId, true)
            }
        },
        onDismiss = { pendingEnableAlarmId = null },
    )

    LaunchedEffect(viewModel, deletedMessage, lockedMessage, undoLabel) {
        var activeSnackbarJob: Job? = null
        viewModel.events.collect { event ->
            when (event) {
                is HomeEvent.AlarmDeleted -> {
                    activeSnackbarJob?.cancel()
                    snackbarHostState.currentSnackbarData?.dismiss()
                    activeSnackbarJob = launch {
                        val timerJob = launch {
                            delay(UNDO_SNACKBAR_DURATION_MS)
                            snackbarHostState.currentSnackbarData?.dismiss()
                        }
                        val result = snackbarHostState.showSnackbar(
                            message = deletedMessage,
                            actionLabel = undoLabel,
                            duration = SnackbarDuration.Indefinite,
                        )
                        timerJob.cancel()
                        if (result == SnackbarResult.ActionPerformed) {
                            viewModel.undoDelete(event.alarm)
                        }
                    }
                }
                HomeEvent.AlarmLocked -> {
                    lockSnapNonce += 1
                    activeSnackbarJob?.cancel()
                    snackbarHostState.currentSnackbarData?.dismiss()
                    activeSnackbarJob = launch {
                        snackbarHostState.showSnackbar(
                            message = lockedMessage,
                            duration = SnackbarDuration.Short,
                        )
                    }
                }
            }
        }
    }

    HomeScreenContent(
        uiState = uiState,
        heroTimerStateFlow = viewModel.heroTimerState,
        snackbarHostState = snackbarHostState,
        bannerRemainingCount = bannerRemainingCount,
        lockSnapNonce = lockSnapNonce,
        onBannerClick = { onOpenSetupWizard(false) },
        onDismissBanner = {
            scope.launch {
                AppContainer.reliabilityStore.dismissBannerForDate(formatLocalDateYyyyMmDd())
            }
        },
        onAddAlarm = onAddAlarm,
        onEditAlarm = onEditAlarm,
        onToggleAlarm = { alarmId, enabled ->
            if (enabled && !AppContainer.reliabilityGate.canSave()) {
                pendingEnableAlarmId = alarmId
            } else {
                viewModel.toggleAlarm(alarmId, enabled)
            }
        },
        onDeleteAlarm = viewModel::deleteAlarm,
        onDuplicateAlarm = viewModel::duplicateAlarm,
        onRetry = viewModel::retry,
        modifier = modifier,
    )
}

@Composable
internal fun HomeScreenContent(
    uiState: HomeUiState,
    heroTimerStateFlow: StateFlow<HeroTimerState>? = null,
    snackbarHostState: SnackbarHostState,
    onAddAlarm: () -> Unit,
    onEditAlarm: (Long) -> Unit,
    onToggleAlarm: (Long, Boolean) -> Unit,
    onDeleteAlarm: (Alarm) -> Unit,
    onDuplicateAlarm: (Alarm) -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    bannerRemainingCount: Int? = null,
    lockSnapNonce: Int = 0,
    onBannerClick: () -> Unit = {},
    onDismissBanner: () -> Unit = {},
) {
    val colors = RiseupThemeTokens.colors
    val context = LocalContext.current
    val is24Hour = remember(context) { DateFormat.is24HourFormat(context) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = colors.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    modifier = Modifier.padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
                    containerColor = colors.surfaceHigh,
                    contentColor = colors.textPrimary,
                    shape = MaterialTheme.shapes.small,
                    action = data.visuals.actionLabel?.let { label ->
                        {
                            TextButton(
                                onClick = { data.performAction() },
                                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
                                shape = MaterialTheme.shapes.small,
                                colors = ButtonDefaults.textButtonColors(
                                    containerColor = colors.accent,
                                    contentColor = colors.onAccent,
                                ),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }
                        }
                    },
                ) {
                    Text(
                        text = data.visuals.message,
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.textPrimary,
                    )
                }
            }
        },
        floatingActionButton = {
            if (uiState is HomeUiState.Content) {
                ExtendedFloatingActionButton(
                    onClick = onAddAlarm,
                    containerColor = colors.accent,
                    contentColor = colors.onAccent,
                    shape = CircleShape,
                    modifier = Modifier.defaultMinSize(minHeight = 56.dp),
                    icon = { PlusOutlineIcon(tint = colors.onAccent) },
                    text = {
                        Text(
                            text = stringResource(R.string.fab_add_alarm),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    },
                )
            }
        },
    ) { innerPadding ->
        when (uiState) {
            HomeUiState.Loading -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    Text(
                        text = stringResource(R.string.title_home),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    LoadingSkeletonCards()
                }
            }
            HomeUiState.Empty -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    Text(
                        text = stringResource(R.string.title_home),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    if (bannerRemainingCount != null) {
                        HomeReliabilityBanner(
                            remainingCount = bannerRemainingCount,
                            onTap = onBannerClick,
                            onDismiss = onDismissBanner,
                        )
                    }
                    EmptyAlarmsCard(onAddAlarm = onAddAlarm)
                }
            }
            HomeUiState.Error -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = RiseupSpacing.Space24, vertical = RiseupSpacing.Space24),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    Text(
                        text = stringResource(R.string.title_home),
                        style = MaterialTheme.typography.titleLarge,
                        color = colors.textPrimary,
                    )
                    ErrorAlarmsCard(onRetry = onRetry)
                }
            }
            is HomeUiState.Content -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(
                        start = RiseupSpacing.Space24,
                        end = RiseupSpacing.Space24,
                        top = RiseupSpacing.Space24,
                        bottom = RiseupSpacing.Space32 + RiseupSpacing.Space32 + RiseupSpacing.Space32,
                    ),
                    verticalArrangement = Arrangement.spacedBy(RiseupSpacing.Space16),
                ) {
                    item(key = "home_title", contentType = "header") {
                        Text(
                            text = stringResource(R.string.title_home),
                            style = MaterialTheme.typography.titleLarge,
                            color = colors.textPrimary,
                        )
                    }
                    if (bannerRemainingCount != null) {
                        item(key = "home_reliability_banner", contentType = "banner") {
                            HomeReliabilityBanner(
                                remainingCount = bannerRemainingCount,
                                onTap = onBannerClick,
                                onDismiss = onDismissBanner,
                            )
                        }
                    }
                    item(key = "home_hero", contentType = "hero") {
                        if (heroTimerStateFlow != null) {
                            HeroNextAlarmCardHost(
                                heroTimerStateFlow = heroTimerStateFlow,
                                is24Hour = is24Hour,
                            )
                        } else {
                            HeroNextAlarmCard(
                                nextTriggerMillis = uiState.nextTriggerMillis,
                                nextAlarm = uiState.nextAlarm,
                                nowMillis = uiState.nowMillis,
                                is24Hour = is24Hour,
                            )
                        }
                    }
                    items(
                        items = uiState.alarmRows,
                        key = { row -> row.id },
                        contentType = { "alarm_card" },
                    ) { row ->
                        SwipeableAlarmItem(
                            alarmRow = row,
                            is24Hour = is24Hour,
                            lockSnapNonce = lockSnapNonce,
                            onEdit = { onEditAlarm(row.id) },
                            onToggle = { enabled -> onToggleAlarm(row.id, enabled) },
                            onDelete = { onDeleteAlarm(row.rawAlarm) },
                            onDuplicate = { onDuplicateAlarm(row.rawAlarm) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SwipeableAlarmItem(
    alarmRow: AlarmCardUiModel,
    is24Hour: Boolean,
    lockSnapNonce: Int,
    onEdit: () -> Unit,
    onToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onDuplicate: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    val dismissState = rememberSwipeToDismissBoxState()
    val latestOnDelete by rememberUpdatedState(onDelete)

    LaunchedEffect(dismissState.currentValue, lockSnapNonce) {
        if (dismissState.currentValue == SwipeToDismissBoxValue.EndToStart) {
            if (alarmRow.lockedUntilMillis != null) {
                latestOnDelete()
                dismissState.snapTo(SwipeToDismissBoxValue.Settled)
            } else {
                latestOnDelete()
                if (lockSnapNonce > 0) {
                    dismissState.snapTo(SwipeToDismissBoxValue.Settled)
                }
            }
        }
    }

    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = false,
        enableDismissFromEndToStart = true,
        backgroundContent = {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(MaterialTheme.shapes.medium)
                    .background(colors.danger)
                    .padding(horizontal = RiseupSpacing.Space24),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrashOutlineIcon(tint = colors.onAccent)
                    Text(
                        text = stringResource(R.string.action_delete),
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.onAccent,
                    )
                }
            }
        },
        content = {
            AlarmCard(
                alarm = alarmRow,
                is24Hour = is24Hour,
                onClick = onEdit,
                onToggle = onToggle,
                onDuplicate = onDuplicate,
            )
        },
    )
}

@Composable
private fun HomeReliabilityBanner(
    remainingCount: Int,
    onTap: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = RiseupThemeTokens.colors
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onTap),
        color = colors.surfaceHigh,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(width = 1.dp, color = colors.danger),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = 48.dp)
                .padding(horizontal = RiseupSpacing.Space16, vertical = RiseupSpacing.Space8),
            horizontalArrangement = Arrangement.spacedBy(RiseupSpacing.Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.setup_home_banner, remainingCount),
                style = MaterialTheme.typography.bodyLarge,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.defaultMinSize(minHeight = 48.dp),
            ) {
                Text(
                    text = stringResource(R.string.action_dismiss),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textPrimary,
                )
            }
        }
    }
}
