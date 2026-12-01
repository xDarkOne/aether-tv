package dev.xdark.aethertv.data

import android.content.Context
import android.os.Environment
import dev.xdark.aethertv.model.LauncherPrefs
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

class PrefsStore(private val context: Context) {
    private val file = File(context.filesDir, "aether_prefs.json")
    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    suspend fun load(): LauncherPrefs = withContext(Dispatchers.IO) {
        if (!file.exists()) return@withContext LauncherPrefs()
        runCatching { json.decodeFromString<LauncherPrefs>(file.readText()) }
            .getOrDefault(LauncherPrefs())
    }

    suspend fun save(prefs: LauncherPrefs) = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(json.encodeToString(prefs))
            if (!tmp.renameTo(file)) {
                file.writeText(json.encodeToString(prefs))
                tmp.delete()
            }
        }
    }

    private fun backupCandidates(): List<File> {
        val list = mutableListOf<File>()
        runCatching {
            val downloads = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (downloads != null) list += File(downloads, BACKUP_FILE_NAME)
        }
        context.getExternalFilesDir(null)?.let { list += File(it, BACKUP_FILE_NAME) }
        list += File(context.filesDir, BACKUP_FILE_NAME)
        return list
    }

    suspend fun exportBackup(prefs: LauncherPrefs): Result<String> = withContext(Dispatchers.IO) {
        val encoded = json.encodeToString(prefs)
        for (target in backupCandidates()) {
            val ok = runCatching {
                target.parentFile?.mkdirs()
                target.writeText(encoded)
                true
            }.getOrDefault(false)
            if (ok) return@withContext Result.success(target.name)
        }
        Result.failure(IllegalStateException("Не удалось записать бэкап"))
    }

    suspend fun importBackup(): Result<LauncherPrefs> = withContext(Dispatchers.IO) {
        for (candidate in backupCandidates()) {
            if (!candidate.isFile) continue
            val parsed = runCatching {
                json.decodeFromString<LauncherPrefs>(candidate.readText())
            }.getOrNull()
            if (parsed != null) {
                save(parsed)
                return@withContext Result.success(parsed)
            }
        }
        Result.failure(IllegalStateException("Файл бэкапа не найден"))
    }

    private companion object {
        const val BACKUP_FILE_NAME = "aether_tv_backup.json"
    }
}
