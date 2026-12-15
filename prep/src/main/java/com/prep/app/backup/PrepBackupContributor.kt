package com.prep.app.backup

import android.content.Context
import com.operations.backupkit.AppId
import com.operations.backupkit.BackupContributor
import com.operations.backupkit.BackupSink
import com.operations.backupkit.BackupSource
import com.prep.app.data.BagStore
import com.prep.app.data.MealStore
import com.prep.app.data.PrepPrefs
import com.prep.app.data.ScheduleStore
import java.io.File

/**
 * Prep's slice of the archive: its preferences (who runs cold or warm, the notification hours) and
 * the household's files: checklist items and ticks, everyone's schedules and days off, and who
 * each planned meal is for. The meals themselves are LifeOps' menu rows, carried in its slice.
 *
 * That is everything Prep owns. The pollen key is not here: its device copy is excluded on purpose
 * and the vault carries it. The pollen cache lives in `cache/` and is not carried either. The people it dresses are People's and travel in People's slice; the
 * forecast is LifeOps' cache and is stale by the time any restore happens anyway. A restore that
 * brings People back without this file loses nothing but the tweaks, and every card falls back to
 * dressing by age alone.
 *
 * Restore writes the file in place, like every other preferences slice in the suite, so the values
 * take effect once the sandbox restarts after the restore.
 */
class PrepBackupContributor(private val context: Context) : BackupContributor {

    override val appId = AppId.PREP
    override val displayName = "Prep"
    override val dataVersion = 1

    override fun backup(sink: BackupSink) {
        files().forEach { (entry, file) ->
            if (file.exists()) sink.entry(entry).use { out -> file.inputStream().use { it.copyTo(out) } }
        }
    }

    override fun restore(source: BackupSource) {
        files().forEach { (entry, file) ->
            source.open(entry)?.use { input ->
                file.parentFile?.mkdirs()
                file.outputStream().use { input.copyTo(it) }
            }
        }
    }

    private fun files(): List<Pair<String, File>> = listOf(
        ENTRY to prefsFile(),
        BAG_ENTRY to File(File(context.filesDir, BagStore.DIR_NAME), BagStore.FILE_NAME),
        SCHEDULE_ENTRY to File(File(context.filesDir, BagStore.DIR_NAME), ScheduleStore.FILE_NAME),
        MEALS_ENTRY to File(File(context.filesDir, BagStore.DIR_NAME), MealStore.FILE_NAME)
    )

    private fun prefsFile() =
        File(File(context.applicationInfo.dataDir, "shared_prefs"), "${PrepPrefs.FILE_NAME}.xml")

    private companion object {
        const val ENTRY = "shared_prefs/${PrepPrefs.FILE_NAME}.xml"
        const val BAG_ENTRY = "${BagStore.DIR_NAME}/${BagStore.FILE_NAME}"
        const val SCHEDULE_ENTRY = "${BagStore.DIR_NAME}/${ScheduleStore.FILE_NAME}"
        const val MEALS_ENTRY = "${BagStore.DIR_NAME}/${MealStore.FILE_NAME}"
    }
}
