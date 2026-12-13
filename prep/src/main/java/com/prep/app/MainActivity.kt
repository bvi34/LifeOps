package com.prep.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prep.app.ui.PrepActions
import com.prep.app.ui.PrepScreen
import com.prep.app.ui.PrepViewModel
import com.prep.app.ui.SettingsDialog
import com.prep.app.ui.theme.PrepTheme

/**
 * Prep's single screen. Coming to the foreground tops the forecast up if it has aged out and
 * re-reads the calendar, Health and People, because that is the moment the answer has to be right:
 * somebody is about to get a child dressed.
 */
class MainActivity : ComponentActivity() {

    private val vm: PrepViewModel by lazy {
        ViewModelProvider(this, PrepViewModel.Factory(application))[PrepViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PrepTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                val ticks by vm.ticks.collectAsStateWithLifecycle()
                val reminders by vm.reminders.collectAsStateWithLifecycle()
                var settingsOpen by remember { mutableStateOf(false) }
                var hasKey by remember { mutableStateOf(vm.hasPollenKey()) }
                val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

                PrepScreen(
                    state = state,
                    ticks = ticks,
                    actions = PrepActions(
                        selectDay = vm::selectDay,
                        refresh = { vm.refresh(force = true) },
                        tolerance = vm::setTolerance,
                        toggle = vm::toggle,
                        addItem = vm::addItem,
                        removeItem = vm::removeItem,
                        openSettings = {
                            hasKey = vm.hasPollenKey()
                            settingsOpen = true
                        },
                        openPeople = { startActivity(Intent(this, com.people.app.MainActivity::class.java)) },
                        openWeather = {
                            startActivity(
                                Intent(this, com.lifeops.app.MainActivity::class.java).putExtra(
                                    com.lifeops.app.MainActivity.EXTRA_OPEN_DESTINATION,
                                    com.lifeops.app.MainActivity.DEST_WEATHER
                                )
                            )
                        }
                    )
                )

                if (settingsOpen) {
                    SettingsDialog(
                        reminders = reminders,
                        hasPollenKey = hasKey,
                        onReminders = vm::setReminders,
                        onNeedNotificationPermission = {
                            val granted = ContextCompat.checkSelfPermission(
                                this, Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                        },
                        onSaveKey = {
                            vm.savePollenKey(it)
                            hasKey = true
                        },
                        onClearKey = {
                            vm.clearPollenKey()
                            hasKey = false
                        },
                        onDismiss = { settingsOpen = false }
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
