package com.prep.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.prep.app.ui.PrepScreen
import com.prep.app.ui.PrepViewModel
import com.prep.app.ui.theme.PrepTheme

/**
 * Prep's single screen. Coming to the foreground tops the forecast up if it has aged out, because
 * that is the moment the number has to be right: somebody is about to get a child dressed.
 */
class MainActivity : ComponentActivity() {

    private val vm: PrepViewModel by lazy {
        val app = PrepApp.get(this)
        ViewModelProvider(this, PrepViewModel.Factory(app.people, app.weather, app.prefs))[PrepViewModel::class.java]
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PrepTheme {
                val state by vm.state.collectAsStateWithLifecycle()
                PrepScreen(
                    state = state,
                    onSelectDay = vm::selectDay,
                    onRefresh = { vm.refresh(force = true) },
                    onTolerance = vm::setTolerance,
                    onOpenPeople = {
                        startActivity(Intent(this, com.people.app.MainActivity::class.java))
                    },
                    onOpenWeather = {
                        startActivity(
                            Intent(this, com.lifeops.app.MainActivity::class.java).putExtra(
                                com.lifeops.app.MainActivity.EXTRA_OPEN_DESTINATION,
                                com.lifeops.app.MainActivity.DEST_WEATHER
                            )
                        )
                    }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refresh()
    }
}
