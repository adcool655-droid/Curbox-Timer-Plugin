package neth.iecal.curboxtablepresence

import android.app.Activity
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/*
 * A backup is a zip of the settings (including timers and eye calibration) and the study
 * calibration files. Study time and unlocks are left out, so restoring can't bring back
 * time that was never earned or was cancelled.
 */
private const val SETTINGS = "settings.json"
private val calibrationName = Regex("focus_gaze_[A-Za-z0-9_]+\\.bin")
private const val MAX_ENTRY = 2 * 1024 * 1024

/** The chosen Curbox install belongs to this phone, so it stays out too. */
private fun Store.configKeys() = p.all.keys - progress().keys - "curbox"

private fun calibrationFiles(context: Context) =
    context.filesDir.listFiles().orEmpty().filter { calibrationName.matches(it.name) }

private fun writeBackup(context: Context, uri: Uri) {
    val store = Store(context)
    val all = store.p.all
    val settings = JSONObject()
    for (key in store.configKeys()) {
        val (type, value) = when (val v = all[key]) {
            is Boolean -> "b" to v
            is Int -> "i" to v
            is Long -> "l" to v
            is Float -> "f" to v.toDouble()
            is String -> "s" to v
            is Set<*> -> "set" to JSONArray(v.toList())
            else -> continue
        }
        settings.put(key, JSONArray().put(type).put(value))
    }
    ZipOutputStream(context.contentResolver.openOutputStream(uri, "wt")!!).use { zip ->
        zip.putNextEntry(ZipEntry(SETTINGS))
        zip.write(JSONObject().put("version", 1).put("settings", settings).toString().toByteArray())
        for (file in calibrationFiles(context)) {
            zip.putNextEntry(ZipEntry(file.name))
            zip.write(file.readBytes())
        }
    }
}

/** Reads and checks the whole file before changing anything. */
private fun restoreBackup(context: Context, uri: Uri) {
    val entries = mutableMapOf<String, ByteArray>()
    ZipInputStream(context.contentResolver.openInputStream(uri)!!).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            // Only known names, so a crafted file can't write anywhere else.
            if (entry.name != SETTINGS && !calibrationName.matches(entry.name)) continue
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                require(out.size() <= MAX_ENTRY)
            }
            entries[entry.name] = out.toByteArray()
            require(entries.size <= 100)
        }
    }
    val json = JSONObject(String(entries.getValue(SETTINGS)))
    require(json.getInt("version") == 1)
    val settings = json.getJSONObject("settings")

    val store = Store(context)
    val keep = store.progress().keys + "curbox"
    val edit = store.p.edit()
    store.configKeys().forEach { edit.remove(it) }
    for (key in settings.keys()) {
        if (key in keep || key == "curbox") continue
        val pair = settings.getJSONArray(key)
        when (pair.getString(0)) {
            "b" -> edit.putBoolean(key, pair.getBoolean(1))
            "i" -> edit.putInt(key, pair.getInt(1))
            "l" -> edit.putLong(key, pair.getLong(1))
            "f" -> edit.putFloat(key, pair.getDouble(1).toFloat())
            "s" -> edit.putString(key, pair.getString(1))
            "set" -> pair.getJSONArray(1).let { a -> edit.putStringSet(key, (0 until a.length()).map(a::getString).toSet()) }
        }
    }
    calibrationFiles(context).forEach { it.delete() }
    entries.filterKeys { it != SETTINGS }.forEach { (name, bytes) -> File(context.filesDir, name).writeBytes(bytes) }
    edit.commit()
}

@Composable
fun BackupControls(activity: Activity) {
    var message by remember { mutableStateOf("") }
    var chosen by remember { mutableStateOf<Uri?>(null) }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) message = runCatching { writeBackup(activity, uri) }
            .fold({ "Backup saved." }, { "Could not save the backup." })
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { chosen = it }
    Row {
        TextButton({ save.launch("FocusCam-backup-${LocalDate.now()}.zip") }) { Text("Back up") }
        TextButton({ open.launch(arrayOf("*/*")) }) { Text("Restore") }
    }
    if (message.isNotEmpty()) Text(message)
    chosen?.let { uri ->
        AlertDialog(onDismissRequest = { chosen = null }, title = { Text("Restore this backup?") },
            text = { Text("It replaces your settings, timers and calibration. Study time stays as it is.") },
            confirmButton = { TextButton({
                chosen = null
                // Restarting the screen reloads everything, camera included.
                runCatching { restoreBackup(activity, uri) }
                    .fold({ activity.recreate() }, { message = "That isn't a FocusCam backup." })
            }) { Text("Restore") } },
            dismissButton = { TextButton({ chosen = null }) { Text("Cancel") } })
    }
}
