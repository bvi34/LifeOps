package com.prep.app

import android.app.Application
import android.content.Context
import com.lifeops.app.LifeOpsApp
import com.people.app.PeopleApp
import com.prep.app.data.PrepPrefs

/**
 * Prep's runtime container, mirroring the other hosted apps: the Operations Sandbox [Application]
 * calls [install] once, and the activity resolves it with [get].
 *
 * It holds one store of its own and two borrowed ones. People and LifeOps are reached through their
 * own containers rather than by opening their databases, so Prep sees exactly the rows those apps
 * see — and a People restore, which swaps People's database file, is picked up the next time the
 * roster flow emits rather than leaving Prep holding a closed handle.
 */
class PrepApp private constructor(private val app: Application) {

    val prefs by lazy { PrepPrefs(app) }

    val people get() = PeopleApp.get(app).repository

    val weather get() = LifeOpsApp.get(app).weatherRepository

    companion object {
        @Volatile
        private var instance: PrepApp? = null

        fun install(app: Application): PrepApp =
            instance ?: synchronized(this) {
                instance ?: PrepApp(app).also { instance = it }
            }

        fun get(context: Context): PrepApp =
            instance ?: synchronized(this) {
                instance ?: PrepApp(context.applicationContext as Application).also { instance = it }
            }

        fun getOrNull(): PrepApp? = instance
    }
}
