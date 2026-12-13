package com.prep.app.backup

import android.content.Context
import com.operations.backupkit.AppId
import com.operations.backupkit.BackupContributor
import com.operations.backupkit.BackupSink
import com.operations.backupkit.BackupSource
import com.prep.app.data.PrepPrefs
import java.io.File

/**
 * Prep's slice of the archive: one preferences file, saying who runs cold and who runs warm.
 *
 * That is everything Prep owns. The people it dresses are People's and travel in People's slice; the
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
        val file = prefsFile()
        if (file.exists()) {
            sink.entry(ENTRY).use { out -> file.inputStream().use { it.copyTo(out) } }
        }
    }

    override fun restore(source: BackupSource) {
        source.open(ENTRY)?.use { input ->
            val file = prefsFile()
            file.parentFile?.mkdirs()
            file.outputStream().use { input.copyTo(it) }
        }
    }

    private fun prefsFile() =
        File(File(context.applicationInfo.dataDir, "shared_prefs"), "${PrepPrefs.FILE_NAME}.xml")

    private companion object {
        const val ENTRY = "shared_prefs/${PrepPrefs.FILE_NAME}.xml"
    }
}
