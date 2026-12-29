package com.haebi.petworld

import android.content.Intent
import androidx.compose.runtime.mutableStateOf
import com.haebi.petworld.reminders.CareReminders
import com.haebi.petworld.reminders.ReminderTarget
import androidx.compose.runtime.CompositionLocalProvider
import com.haebi.petworld.update.LocalPlayUpdates
import com.haebi.petworld.update.PlayUpdates
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.core.view.WindowCompat
import com.haebi.petworld.ui.theme.ThemeMode
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.haebi.petworld.data.ThemePreferences
import com.haebi.petworld.data.room.PetWorldDatabase
import com.haebi.petworld.data.backup.PetWorldRecoveryJournal
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.haebi.petworld.ui.PetWorldApp
import com.haebi.petworld.ui.screens.PetBackupDialogs
import com.haebi.petworld.ui.theme.PetWorldTheme

class MainActivity : ComponentActivity() {
    private val reminder = mutableStateOf<ReminderTarget?>(null)
    private var recovered = false

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        reminder.value = CareReminders.target(intent)
    }

    private lateinit var playUpdates: PlayUpdates
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        reminder.value = CareReminders.target(intent)
        playUpdates = PlayUpdates(this, savedInstanceState)
        enableEdgeToEdge()

        setContent {
            PetWorldTheme {
                PetWorldSystemBarContrast(ThemeMode.SYSTEM)
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }

        lifecycleScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val app = applicationContext
                    val journal = PetWorldRecoveryJournal(app)
                    if (journal.hasPending()) {
                        journal.recoverIfPending(PetWorldDatabase.get(app), ThemePreferences(app))
                    } else {
                        journal.cleanAbandonedIfIdle()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                setContent {
                    PetWorldTheme {
                        PetWorldSystemBarContrast(ThemeMode.SYSTEM)
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "이전 데이터 복구를 완료하지 못했습니다. 앱 데이터를 변경하지 않고 종료해 주세요. " +
                                    (error.message ?: "복구 저널을 확인할 수 없습니다."),
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
                return@launch
            }
            recovered = true
            CareReminders.reconcile(applicationContext)
            val viewModel = ViewModelProvider(
                this@MainActivity,
                MainViewModel.factory(applicationContext),
            )[MainViewModel::class.java]

            // Fixed Activity registry keys deliver picker results across rotation independently of the current screen.
            val exportLauncher = activityResultRegistry.register(
                "petworld-backup-export",
                ActivityResultContracts.CreateDocument("application/octet-stream"),
            ) { viewModel.backupUi.onExportDestination(it) }
            val restoreLauncher = activityResultRegistry.register(
                "petworld-backup-restore",
                ActivityResultContracts.OpenDocument(),
            ) { viewModel.backupUi.onRestoreFile(it) }

            setContent {
                val themeMode = viewModel.themeMode.collectAsStateWithLifecycle().value
                val state = viewModel.petUiState.collectAsStateWithLifecycle().value
                val care = viewModel.careFeed.collectAsStateWithLifecycle().value
                val restoring = viewModel.restoring.collectAsStateWithLifecycle().value
                val recoveryBlocked = viewModel.recoveryBlocked.collectAsStateWithLifecycle().value

                PetWorldTheme(themeMode = themeMode) {
                    PetWorldSystemBarContrast(themeMode)
                    if (recoveryBlocked) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                "복원 후 데이터를 안전하게 되돌리지 못했습니다. " +
                                    "앱을 다시 실행하여 자동 복구를 진행해 주세요. " +
                                    "복구에 실패한다면 데이터를 변경하지 마세요.",
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else {
                        CompositionLocalProvider(LocalPlayUpdates provides playUpdates) {
                            PetWorldApp(
                                themeMode = themeMode,
                                petState = state,
                                observeHealth = viewModel::observeHealth,
                                healthCounts = viewModel.healthCounts,
                                saveHealth = viewModel::saveHealth,
                                routines = viewModel.routineState.collectAsStateWithLifecycle().value,
                                recent = viewModel.recent.collectAsStateWithLifecycle().value,
                                onChange = viewModel::changeRoutine,
                                retryRoutines = viewModel::retryRoutines,
                                reminder = reminder.value,
                                consumeReminder = {
                                    reminder.value = null
                                    setIntent(Intent(this@MainActivity, MainActivity::class.java))
                                },
                                careFeed = care,
                                photoStore = viewModel.photoStore,
                                onThemeModeChange = viewModel::setThemeMode,
                                onSelectPet = viewModel::selectPet,
                                onSavePet = viewModel::savePet,
                                onSaveAdoptionChecklist = viewModel::saveAdoptionChecklist,
                                onArchivedChange = viewModel::setArchived,
                                onDeletePet = viewModel::deletePet,
                                onRetry = viewModel::refreshPets,
                                onSaveCare = viewModel::saveCare,
                                onDeleteCare = viewModel::deleteCare,
                                onRetryCare = viewModel::retryCare,
                                onCareReadScopeChange = viewModel::setCareReadScope,
                                observeCareHistory = viewModel::observeCareHistory,
                                restoring = restoring,
                                backupUi = viewModel.backupUi,
                                onPickRestore = {
                                    restoreLauncher.launch(arrayOf("application/octet-stream", "application/zip", "*/*"))
                                },
                            )
                        }
                        PetBackupDialogs(state = viewModel.backupUi, launchExport = { exportLauncher.launch(it) })
                    }
                }
            }
        }
    }
    @Composable
    private fun PetWorldSystemBarContrast(mode: ThemeMode) {
        val dark = mode.shouldUseDark(isSystemInDarkTheme())
        SideEffect {
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }


    override fun onResume() {
        super.onResume()
        if (recovered) CareReminders.reconcile(applicationContext)
        playUpdates.resume()
    }

    override fun onPause() {
        playUpdates.pause()
        super.onPause()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        playUpdates.result(requestCode, resultCode)
    }

    override fun onDestroy() {
        playUpdates.close()
        super.onDestroy()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        playUpdates.save(outState)
        super.onSaveInstanceState(outState)
    }
}
