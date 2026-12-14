package com.prep.app

import android.app.Application
import android.content.Context
import com.prep.app.data.BagStore
import com.prep.app.data.MealStore
import com.prep.app.data.PollenKey
import com.prep.app.data.PollenRepository
import com.prep.app.data.PrepPrefs
import com.prep.app.data.PrepSources
import com.prep.app.data.ScheduleStore
import com.prep.app.notify.PrepReminders

/**
 * Prep's runtime container, mirroring the other hosted apps: the Operations Sandbox [Application]
 * calls [install] once, and the activity and workers resolve it with [get].
 *
 * It holds a few small stores of its own (settings, the household's checklist items, schedules
 * and days off, who each meal is for) and the pollen cache; everything else is borrowed, live, from the apps that own it — see [PrepSources].
 */
class PrepApp private constructor(private val app: Application) {

    val prefs by lazy { PrepPrefs(app) }
    val bag by lazy { BagStore(app) }
    val pollenKey by lazy { PollenKey(app) }
    val pollen by lazy { PollenRepository(app, pollenKey) }
    val schedules by lazy { ScheduleStore(app) }
    val meals by lazy { MealStore(app) }
    val sources by lazy { PrepSources(app, prefs, bag, pollen, schedules, meals) }

    companion object {
        @Volatile
        private var instance: PrepApp? = null

        fun install(app: Application): PrepApp =
            instance ?: synchronized(this) {
                instance ?: PrepApp(app).also {
                    instance = it
                    // WorkManager's own store survives a restart but not a reinstall or a cleared
                    // app, so the evening and morning notifications are re-registered every start.
                    PrepReminders.sync(app, it.prefs.reminders.value)
                }
            }

        fun get(context: Context): PrepApp =
            instance ?: synchronized(this) {
                instance ?: PrepApp(context.applicationContext as Application).also { instance = it }
            }

        fun getOrNull(): PrepApp? = instance
    }
}
