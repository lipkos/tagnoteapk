package com.tagnote.app

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.service.quicksettings.TileService
import android.os.Bundle
import android.util.Base64
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.ArrowBackIosNew
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class Note(
    val id: Long,
    val text: String,
    val updatedAt: Long,
    val pinned: Boolean,
    val reminderAt: Long? = null,
    val imagePaths: List<String> = emptyList(),
    val audioPath: String? = null,
    val deletedAt: Long? = null
) {
    fun tags(): List<String> = Regex("""#[\p{L}\p{N}_-]+""").findAll(text)
        .map { it.value.lowercase() }.distinct().toList()
}

private fun encodeImagePaths(paths: List<String>): String? {
    val clean = paths.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    if (clean.isEmpty()) return null
    return JSONArray(clean).toString()
}

private fun decodeImagePaths(rawJson: String?, legacySingle: String?): List<String> {
    val result = mutableListOf<String>()
    if (!rawJson.isNullOrBlank()) {
        try {
            val arr = JSONArray(rawJson)
            for (i in 0 until arr.length()) {
                val p = arr.optString(i).trim()
                if (p.isNotEmpty() && p !in result) result.add(p)
            }
        } catch (_: Exception) { }
    }
    if (!legacySingle.isNullOrBlank() && legacySingle.trim() !in result) {
        result.add(legacySingle.trim())
    }
    return result
}

class NotesDb(context: Context) :
    SQLiteOpenHelper(context, "tagnote.db", null, 6) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE notes (" +
                "id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "text TEXT NOT NULL, " +
                "updated_at INTEGER NOT NULL, " +
                "pinned INTEGER NOT NULL DEFAULT 0, " +
                "reminder_at INTEGER, " +
                "image_path TEXT, " +
                "image_paths TEXT, " +
                "audio_path TEXT, " +
                "deleted_at INTEGER" +
            ")"
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE notes ADD COLUMN reminder_at INTEGER")
        }
        if (oldVersion < 4) {
            db.execSQL("ALTER TABLE notes ADD COLUMN image_path TEXT")
            db.execSQL("ALTER TABLE notes ADD COLUMN audio_path TEXT")
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE notes ADD COLUMN deleted_at INTEGER")
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE notes ADD COLUMN image_paths TEXT")
            db.rawQuery("SELECT id, image_path FROM notes WHERE image_path IS NOT NULL", null).use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val single = c.getString(1)
                    val encoded = encodeImagePaths(listOfNotNull(single))
                    if (encoded != null) {
                        val cv = ContentValues().apply { put("image_paths", encoded) }
                        db.update("notes", cv, "id=?", arrayOf(id.toString()))
                    }
                }
            }
        }
    }

    private fun readNotesWhere(whereClause: String? = null, orderBy: String): List<Note> {
        val out = mutableListOf<Note>()
        val sql = buildString {
            append("SELECT id,text,updated_at,pinned,reminder_at,image_path,image_paths,audio_path,deleted_at FROM notes")
            if (whereClause != null) append(" WHERE $whereClause")
            append(" ORDER BY $orderBy")
        }
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                val rem = if (c.isNull(4)) null else c.getLong(4)
                val singleImg = if (c.isNull(5)) null else c.getString(5)
                val multiImgJson = if (c.isNull(6)) null else c.getString(6)
                val aud = if (c.isNull(7)) null else c.getString(7)
                val del = if (c.isNull(8)) null else c.getLong(8)
                out.add(
                    Note(
                        id = c.getLong(0),
                        text = c.getString(1),
                        updatedAt = c.getLong(2),
                        pinned = c.getInt(3) == 1,
                        reminderAt = rem,
                        imagePaths = decodeImagePaths(multiImgJson, singleImg),
                        audioPath = aud,
                        deletedAt = del
                    )
                )
            }
        }
        return out
    }

    fun all(): List<Note> = readNotesWhere(
        whereClause = "deleted_at IS NULL",
        orderBy = "pinned DESC, updated_at DESC"
    )

    fun trashed(): List<Note> = readNotesWhere(
        whereClause = "deleted_at IS NOT NULL",
        orderBy = "deleted_at DESC"
    )

    fun save(
        id: Long?,
        text: String,
        pinned: Boolean = false,
        reminderAt: Long? = null,
        imagePaths: List<String> = emptyList(),
        audioPath: String? = null
    ): Long {
        val cleanImages = imagePaths.filter { it.isNotBlank() }.distinct()
        val values = ContentValues().apply {
            put("text", text.trim())
            put("updated_at", System.currentTimeMillis())
            put("pinned", if (pinned) 1 else 0)
            putNull("deleted_at")
            if (reminderAt != null) put("reminder_at", reminderAt) else putNull("reminder_at")
            if (cleanImages.isNotEmpty()) put("image_path", cleanImages.first()) else putNull("image_path")
            val encodedList = encodeImagePaths(cleanImages)
            if (encodedList != null) put("image_paths", encodedList) else putNull("image_paths")
            if (audioPath != null) put("audio_path", audioPath) else putNull("audio_path")
        }
        if (id == null || id < 0) return writableDatabase.insert("notes", null, values)
        writableDatabase.update("notes", values, "id=?", arrayOf(id.toString()))
        return id
    }

    fun setPinned(id: Long, pinned: Boolean) {
        writableDatabase.execSQL("UPDATE notes SET pinned=? WHERE id=?", arrayOf(if (pinned) 1 else 0, id))
    }

    fun clearReminder(id: Long) {
        writableDatabase.execSQL("UPDATE notes SET reminder_at=NULL WHERE id=?", arrayOf(id))
    }

    fun moveToTrash(id: Long) {
        val values = ContentValues().apply {
            put("deleted_at", System.currentTimeMillis())
            put("pinned", 0)
            putNull("reminder_at")
        }
        writableDatabase.update("notes", values, "id=?", arrayOf(id.toString()))
    }

    fun restoreFromTrash(id: Long) {
        val values = ContentValues().apply {
            putNull("deleted_at")
            put("updated_at", System.currentTimeMillis())
        }
        writableDatabase.update("notes", values, "id=?", arrayOf(id.toString()))
    }

    fun deletePermanently(id: Long) {
        readableDatabase.rawQuery("SELECT image_path,image_paths,audio_path FROM notes WHERE id=?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) {
                val singleImg = if (c.isNull(0)) null else c.getString(0)
                val multiJson = if (c.isNull(1)) null else c.getString(1)
                decodeImagePaths(multiJson, singleImg).forEach { File(it).delete() }
                if (!c.isNull(2)) c.getString(2)?.let { File(it).delete() }
            }
        }
        writableDatabase.delete("notes", "id=?", arrayOf(id.toString()))
    }

    fun emptyTrash() {
        trashed().forEach { note ->
            note.imagePaths.forEach { File(it).delete() }
            note.audioPath?.let { File(it).delete() }
        }
        writableDatabase.delete("notes", "deleted_at IS NOT NULL", null)
    }

    fun replaceTag(oldTag: String, newTag: String?) {
        val oldBare = oldTag.removePrefix("#")
        val newBare = newTag?.removePrefix("#")?.trim()?.replace(Regex("""[^\p{L}\p{N}_-]"""), "")
        val rows = all()
        writableDatabase.beginTransaction()
        try {
            rows.forEach { note ->
                val replaced = Regex("""(?i)#${Regex.escape(oldBare)}(?![\p{L}\p{N}_-])""")
                    .replace(note.text) { if (newBare.isNullOrBlank()) "" else "#$newBare" }
                if (replaced != note.text) {
                    val values = ContentValues().apply {
                        put("text", replaced.replace(Regex(" {2,}"), " ").trim())
                        put("updated_at", System.currentTimeMillis())
                    }
                    writableDatabase.update("notes", values, "id=?", arrayOf(note.id.toString()))
                }
            }
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
    }

    data class ImportSummary(val notesCount: Int, val restoredMediaCount: Int, val missingMediaCount: Int)

    fun exportZipBytes(includeMedia: Boolean = true): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(BufferedOutputStream(baos)).use { zos ->
            val notesArray = JSONArray()
            val addedEntries = mutableSetOf<String>()

            all().forEachIndexed { idx, n ->
                val obj = JSONObject()
                    .put("text", n.text)
                    .put("updatedAt", n.updatedAt)
                    .put("pinned", n.pinned)
                if (n.reminderAt != null) obj.put("reminderAt", n.reminderAt)

                val zipImages = JSONArray()
                if (includeMedia && n.imagePaths.isNotEmpty()) {
                    n.imagePaths.forEachIndexed { imgIdx, p ->
                        val f = File(p)
                        if (f.exists() && f.length() in 1L..(15L * 1024L * 1024L)) {
                            val safeName = "media/img_${idx}_${imgIdx}_${f.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
                            if (safeName !in addedEntries) {
                                addedEntries.add(safeName)
                                zos.putNextEntry(ZipEntry(safeName))
                                f.inputStream().use { inp -> inp.copyTo(zos) }
                                zos.closeEntry()
                            }
                            zipImages.put(safeName)
                        }
                    }
                } else if (n.imagePaths.isNotEmpty()) {
                    obj.put("imagePaths", JSONArray(n.imagePaths))
                }
                if (zipImages.length() > 0) obj.put("zipImages", zipImages)

                if (n.audioPath != null) {
                    val af = File(n.audioPath)
                    if (includeMedia && af.exists() && af.length() in 1L..(20L * 1024L * 1024L)) {
                        val safeAudio = "media/voice_${idx}_${af.name.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
                        if (safeAudio !in addedEntries) {
                            addedEntries.add(safeAudio)
                            zos.putNextEntry(ZipEntry(safeAudio))
                            af.inputStream().use { inp -> inp.copyTo(zos) }
                            zos.closeEntry()
                        }
                        obj.put("zipAudio", safeAudio)
                    } else {
                        obj.put("audioPath", n.audioPath)
                    }
                }
                notesArray.put(obj)
            }

            val manifestJson = JSONObject()
                .put("format", "TagNoteBackup")
                .put("version", 8)
                .put("archiveType", "zip")
                .put("notes", notesArray)
                .toString(2)

            zos.putNextEntry(ZipEntry("backup.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
        return baos.toByteArray()
    }

    fun importZipStream(inputStream: java.io.InputStream, filesDir: File): ImportSummary {
        val mediaDir = File(filesDir, "note_media").apply { mkdirs() }
        val voiceDir = File(filesDir, "voice_notes").apply { mkdirs() }
        val stagingDir = File(filesDir, "zip_import_staging").apply {
            deleteRecursively()
            mkdirs()
        }

        var manifestText: String? = null
        val extractedFiles = mutableMapOf<String, File>()

        try {
            ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                var entry: ZipEntry? = zis.nextEntry
                while (entry != null) {
                    val normName = entry.name.removePrefix("./").trim()
                    if (!entry.isDirectory && normName.isNotEmpty()) {
                        if (normName == "backup.json" || normName.endsWith("/backup.json")) {
                            manifestText = zis.readBytes().toString(Charsets.UTF_8)
                        } else {
                            val outStaged = File(stagingDir, normName.replace("/", "_"))
                            outStaged.outputStream().use { out -> zis.copyTo(out) }
                            extractedFiles[normName] = outStaged
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }

            require(!manifestText.isNullOrBlank()) { "В ZIP-архиве не найден backup.json" }
            val root = JSONObject(manifestText!!)
            require(root.optString("format") == "TagNoteBackup") { "Это не резервная копия TagNote" }
            val array = root.getJSONArray("notes")

            var count = 0
            var restoredMedia = 0
            var missingMedia = 0

            writableDatabase.beginTransaction()
            try {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    val text = item.optString("text").trim()

                    val resolvedImages = mutableListOf<String>()
                    if (item.has("zipImages") && !item.isNull("zipImages")) {
                        val zImgs = item.getJSONArray("zipImages")
                        for (j in 0 until zImgs.length()) {
                            val zKey = zImgs.optString(j).removePrefix("./").trim()
                            val staged = extractedFiles[zKey]
                            if (staged != null && staged.exists() && staged.length() > 0L) {
                                val dest = File(mediaDir, "zip_img_${System.currentTimeMillis()}_${i}_$j.jpg")
                                staged.copyTo(dest, overwrite = true)
                                resolvedImages.add(dest.absolutePath)
                                restoredMedia++
                            } else {
                                missingMedia++
                            }
                        }
                    } else if (item.has("imagesBase64") && !item.isNull("imagesBase64")) {
                        val packedArr = item.getJSONArray("imagesBase64")
                        for (j in 0 until packedArr.length()) {
                            val imgObj = packedArr.optJSONObject(j) ?: continue
                            val b64 = imgObj.optString("data")
                            if (b64.isNotEmpty()) {
                                try {
                                    val bytes = Base64.decode(b64, Base64.DEFAULT)
                                    val outFile = File(mediaDir, "imp_${System.currentTimeMillis()}_${i}_$j.jpg")
                                    outFile.writeBytes(bytes)
                                    resolvedImages.add(outFile.absolutePath)
                                    restoredMedia++
                                } catch (_: Exception) {
                                    missingMedia++
                                }
                            }
                        }
                    }
                    if (resolvedImages.isEmpty()) {
                        val singleImg = if (item.has("imagePath") && !item.isNull("imagePath")) item.optString("imagePath") else null
                        val multiJson = if (item.has("imagePaths") && !item.isNull("imagePaths")) item.getJSONArray("imagePaths").toString() else null
                        val rawPaths = decodeImagePaths(multiJson, singleImg)
                        rawPaths.forEach { p ->
                            if (File(p).exists()) {
                                resolvedImages.add(p)
                                restoredMedia++
                            } else {
                                missingMedia++
                            }
                        }
                    }

                    var resolvedAudio: String? = null
                    if (item.has("zipAudio") && !item.isNull("zipAudio")) {
                        val zAudKey = item.getString("zipAudio").removePrefix("./").trim()
                        val stagedAud = extractedFiles[zAudKey]
                        if (stagedAud != null && stagedAud.exists() && stagedAud.length() > 0L) {
                            val destAud = File(voiceDir, "zip_voice_${System.currentTimeMillis()}_$i.m4a")
                            stagedAud.copyTo(destAud, overwrite = true)
                            resolvedAudio = destAud.absolutePath
                            restoredMedia++
                        } else {
                            missingMedia++
                        }
                    } else if (item.has("audioBase64") && !item.isNull("audioBase64")) {
                        val audObj = item.optJSONObject("audioBase64")
                        val b64 = audObj?.optString("data").orEmpty()
                        if (b64.isNotEmpty()) {
                            try {
                                val bytes = Base64.decode(b64, Base64.DEFAULT)
                                val outAudio = File(voiceDir, "imp_voice_${System.currentTimeMillis()}_$i.m4a")
                                outAudio.writeBytes(bytes)
                                resolvedAudio = outAudio.absolutePath
                                restoredMedia++
                            } catch (_: Exception) {
                                missingMedia++
                            }
                        }
                    } else if (item.has("audioPath") && !item.isNull("audioPath")) {
                        val rawAud = item.optString("audioPath")
                        if (rawAud.isNotBlank()) {
                            if (File(rawAud).exists()) {
                                resolvedAudio = rawAud
                                restoredMedia++
                            } else {
                                missingMedia++
                            }
                        }
                    }

                    if (text.isNotEmpty() || resolvedImages.isNotEmpty() || resolvedAudio != null) {
                        val rem = if (item.has("reminderAt") && !item.isNull("reminderAt")) item.optLong("reminderAt") else null
                        val values = ContentValues().apply {
                            put("text", text)
                            put("updated_at", item.optLong("updatedAt", System.currentTimeMillis()))
                            put("pinned", if (item.optBoolean("pinned")) 1 else 0)
                            if (rem != null) put("reminder_at", rem) else putNull("reminder_at")
                            if (resolvedImages.isNotEmpty()) {
                                put("image_path", resolvedImages.first())
                                put("image_paths", encodeImagePaths(resolvedImages))
                            } else {
                                putNull("image_path")
                                putNull("image_paths")
                            }
                            if (resolvedAudio != null) put("audio_path", resolvedAudio) else putNull("audio_path")
                        }
                        writableDatabase.insert("notes", null, values)
                        count++
                    }
                }
                writableDatabase.setTransactionSuccessful()
            } finally {
                writableDatabase.endTransaction()
            }
            return ImportSummary(count, restoredMedia, missingMedia)
        } finally {
            stagingDir.deleteRecursively()
        }
    }

    fun exportJson(includeMedia: Boolean = true): String {
        val array = JSONArray()
        all().forEach { n ->
            val obj = JSONObject()
                .put("text", n.text)
                .put("updatedAt", n.updatedAt)
                .put("pinned", n.pinned)
            if (n.reminderAt != null) obj.put("reminderAt", n.reminderAt)
            if (n.imagePaths.isNotEmpty()) {
                obj.put("imagePaths", JSONArray(n.imagePaths))
                obj.put("imagePath", n.imagePaths.first())
                if (includeMedia) {
                    val packedImages = JSONArray()
                    n.imagePaths.forEach { p ->
                        val f = File(p)
                        if (f.exists() && f.length() in 1L..(12L * 1024L * 1024L)) {
                            try {
                                val b64 = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                                packedImages.put(
                                    JSONObject()
                                        .put("name", f.name)
                                        .put("data", b64)
                                )
                            } catch (_: Exception) { }
                        }
                    }
                    if (packedImages.length() > 0) obj.put("imagesBase64", packedImages)
                }
            }
            if (n.audioPath != null) {
                obj.put("audioPath", n.audioPath)
                if (includeMedia) {
                    val af = File(n.audioPath)
                    if (af.exists() && af.length() in 1L..(15L * 1024L * 1024L)) {
                        try {
                            val b64 = Base64.encodeToString(af.readBytes(), Base64.NO_WRAP)
                            obj.put(
                                "audioBase64",
                                JSONObject()
                                    .put("name", af.name)
                                    .put("data", b64)
                            )
                        } catch (_: Exception) { }
                    }
                }
            }
            array.put(obj)
        }
        return JSONObject()
            .put("format", "TagNoteBackup")
            .put("version", 7)
            .put("mediaEmbedded", includeMedia)
            .put("notes", array)
            .toString(2)
    }

    fun importJson(json: String, filesDir: File): ImportSummary {
        val root = JSONObject(json)
        require(root.optString("format") == "TagNoteBackup") { "Это не резервная копия TagNote" }
        val array = root.getJSONArray("notes")
        val mediaDir = File(filesDir, "note_media").apply { mkdirs() }
        val voiceDir = File(filesDir, "voice_notes").apply { mkdirs() }

        var count = 0
        var restoredMedia = 0
        var missingMedia = 0

        writableDatabase.beginTransaction()
        try {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val text = item.optString("text").trim()

                val resolvedImages = mutableListOf<String>()
                if (item.has("imagesBase64") && !item.isNull("imagesBase64")) {
                    val packedArr = item.getJSONArray("imagesBase64")
                    for (j in 0 until packedArr.length()) {
                        val imgObj = packedArr.optJSONObject(j) ?: continue
                        val b64 = imgObj.optString("data")
                        if (b64.isNotEmpty()) {
                            try {
                                val bytes = Base64.decode(b64, Base64.DEFAULT)
                                val outFile = File(mediaDir, "imp_${System.currentTimeMillis()}_${i}_$j.jpg")
                                outFile.writeBytes(bytes)
                                resolvedImages.add(outFile.absolutePath)
                                restoredMedia++
                            } catch (_: Exception) {
                                missingMedia++
                            }
                        }
                    }
                }
                if (resolvedImages.isEmpty()) {
                    val singleImg = if (item.has("imagePath") && !item.isNull("imagePath")) item.optString("imagePath") else null
                    val multiJson = if (item.has("imagePaths") && !item.isNull("imagePaths")) item.getJSONArray("imagePaths").toString() else null
                    val rawPaths = decodeImagePaths(multiJson, singleImg)
                    rawPaths.forEach { p ->
                        if (File(p).exists()) {
                            resolvedImages.add(p)
                            restoredMedia++
                        } else {
                            missingMedia++
                        }
                    }
                }

                var resolvedAudio: String? = null
                if (item.has("audioBase64") && !item.isNull("audioBase64")) {
                    val audObj = item.optJSONObject("audioBase64")
                    val b64 = audObj?.optString("data").orEmpty()
                    if (b64.isNotEmpty()) {
                        try {
                            val bytes = Base64.decode(b64, Base64.DEFAULT)
                            val outAudio = File(voiceDir, "imp_voice_${System.currentTimeMillis()}_$i.m4a")
                            outAudio.writeBytes(bytes)
                            resolvedAudio = outAudio.absolutePath
                            restoredMedia++
                        } catch (_: Exception) {
                            missingMedia++
                        }
                    }
                } else if (item.has("audioPath") && !item.isNull("audioPath")) {
                    val rawAud = item.optString("audioPath")
                    if (rawAud.isNotBlank()) {
                        if (File(rawAud).exists()) {
                            resolvedAudio = rawAud
                            restoredMedia++
                        } else {
                            missingMedia++
                        }
                    }
                }

                if (text.isNotEmpty() || resolvedImages.isNotEmpty() || resolvedAudio != null) {
                    val rem = if (item.has("reminderAt") && !item.isNull("reminderAt")) item.optLong("reminderAt") else null
                    val values = ContentValues().apply {
                        put("text", text)
                        put("updated_at", item.optLong("updatedAt", System.currentTimeMillis()))
                        put("pinned", if (item.optBoolean("pinned")) 1 else 0)
                        if (rem != null) put("reminder_at", rem) else putNull("reminder_at")
                        if (resolvedImages.isNotEmpty()) {
                            put("image_path", resolvedImages.first())
                            put("image_paths", encodeImagePaths(resolvedImages))
                        } else {
                            putNull("image_path")
                            putNull("image_paths")
                        }
                        if (resolvedAudio != null) put("audio_path", resolvedAudio) else putNull("audio_path")
                    }
                    writableDatabase.insert("notes", null, values)
                    count++
                }
            }
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
        return ImportSummary(count, restoredMedia, missingMedia)
    }
}

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("tagnote_prefs", Context.MODE_PRIVATE)

    var quickShadeTileEnabled: Boolean
        get() = prefs.getBoolean("quick_shade_tile_enabled", false)
        set(value) = prefs.edit().putBoolean("quick_shade_tile_enabled", value).apply()

    var mainScreenFilterEnabled: Boolean
        get() = prefs.getBoolean("main_screen_filter_enabled", false)
        set(value) = prefs.edit().putBoolean("main_screen_filter_enabled", value).apply()

    var customTags: List<String>
        get() {
            val raw = prefs.getString("custom_tags_json", null) ?: return emptyList()
            return try {
                val arr = JSONArray(raw)
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val t = arr.optString(i).trim().lowercase()
                    if (t.isNotEmpty() && t !in out) out.add(t)
                }
                out
            } catch (_: Exception) {
                emptyList()
            }
        }
        set(value) {
            val clean = value.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()
            prefs.edit().putString("custom_tags_json", JSONArray(clean).toString()).apply()
        }

    var darkTheme: Boolean
        get() = prefs.getBoolean("dark_theme", true)
        set(value) = prefs.edit().putBoolean("dark_theme", value).apply()

    var autoBackupEnabled: Boolean
        get() = prefs.getBoolean("auto_backup_enabled", false)
        set(value) = prefs.edit().putBoolean("auto_backup_enabled", value).apply()

    var autoBackupUri: String?
        get() = prefs.getString("auto_backup_uri", null)
        set(value) = prefs.edit().putString("auto_backup_uri", value).apply()

    var wallpaperPath: String?
        get() = prefs.getString("wallpaper_path", null)
        set(value) = prefs.edit().putString("wallpaper_path", value).apply()

    var wallpaperDim: Float
        get() = prefs.getFloat("wallpaper_dim", 0.58f)
        set(value) = prefs.edit().putFloat("wallpaper_dim", value).apply()
}

private fun formatDuration(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val mins = totalSec / 60
    val secs = totalSec % 60
    return String.format(Locale.getDefault(), "%02d:%02d", mins, secs)
}

private fun probeAudioDurationMs(path: String): Int {
    if (!File(path).exists()) return 0
    val retriever = MediaMetadataRetriever()
    return try {
        retriever.setDataSource(path)
        val durStr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
        durStr?.toIntOrNull()?.coerceAtLeast(0) ?: 0
    } catch (_: Exception) {
        0
    } finally {
        try {
            retriever.release()
        } catch (_: Exception) { }
    }
}

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_QUICK_NOTE = "com.tagnote.app.ACTION_QUICK_NOTE"
    }

    private lateinit var db: NotesDb
    private lateinit var prefs: AppPrefs
    private var exportText = ""
    private var onImportedCallback: (() -> Unit)? = null
    private var onWallpaperChangedCallback: (() -> Unit)? = null
    private var onAutoBackupUriSelectedCallback: ((Uri) -> Unit)? = null
    private var onNoteImagePickedCallback: ((String) -> Unit)? = null
    private var onAudioPermissionResultCallback: ((Boolean) -> Unit)? = null

    private val audioPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted: Boolean ->
        onAudioPermissionResultCallback?.invoke(granted)
    }

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportText) }
            Toast.makeText(this, "Резервная копия JSON сохранена", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportZipLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openOutputStream(uri)?.use { out -> out.write(exportZipBytes) }
                Toast.makeText(this, "Резервная копия ZIP сохранена", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка сохранения ZIP: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val importZipLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.openInputStream(uri)?.use { inp ->
                    val res = db.importZipStream(inp, filesDir)
                    onImportedCallback?.invoke()
                    val msg = buildString {
                        append("Импортировано из ZIP — заметок: ${res.notesCount}")
                        if (res.restoredMediaCount > 0) append(", медиафайлов: ${res.restoredMediaCount}")
                        if (res.missingMediaCount > 0) append(" (не найдено файлов: ${res.missingMediaCount})")
                    }
                    Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Toast.makeText(this, "Ошибка импорта ZIP: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val autoBackupCreateLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            try {
                contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) { }
            prefs.autoBackupUri = uri.toString()
            prefs.autoBackupEnabled = true
            onAutoBackupUriSelectedCallback?.invoke(uri)
        }
    }

    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@registerForActivityResult
            val res = db.importJson(json, filesDir)
            onImportedCallback?.invoke()
            val msg = buildString {
                append("Импортировано заметок: ${res.notesCount}")
                if (res.restoredMediaCount > 0) append(", медиафайлов: ${res.restoredMediaCount}")
                if (res.missingMediaCount > 0) append(" (не найдено файлов: ${res.missingMediaCount})")
            }
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            Toast.makeText(this, "Ошибка импорта: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    private val pickWallpaperLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val destFile = File(filesDir, "custom_wallpaper.img")
                contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                }
                prefs.wallpaperPath = destFile.absolutePath
                onWallpaperChangedCallback?.invoke()
                Toast.makeText(this, "Фоновое изображение установлено", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Не удалось загрузить картинку: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val pickNoteImageLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val mediaDir = File(filesDir, "note_media").apply { mkdirs() }
                val destFile = File(mediaDir, "img_${System.currentTimeMillis()}_${(100..999).random()}.jpg")
                contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output -> input.copyTo(output) }
                }
                onNoteImagePickedCallback?.invoke(destFile.absolutePath)
                Toast.makeText(this, "Картинка добавлена в заметку", Toast.LENGTH_SHORT).show()
            } catch (e: Exception) {
                Toast.makeText(this, "Не удалось добавить картинку: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val notifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private fun setQuickShadeTileState(enabled: Boolean) {
        try {
            val comp = android.content.ComponentName(this, QuickNoteTileService::class.java)
            val newState = if (enabled) {
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            } else {
                PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            }
            packageManager.setComponentEnabledSetting(
                comp,
                newState,
                PackageManager.DONT_KILL_APP
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                try {
                    TileService.requestListeningState(this, comp)
                } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }

    private var quickNoteTriggerKey by mutableIntStateOf(0)
    private var pendingOpenNoteId by mutableLongStateOf(-1L)
    private var pendingOpenNoteTrigger by mutableIntStateOf(0)
    private var exportZipBytes: ByteArray = ByteArray(0)

    private fun consumeIntentExtras(targetIntent: Intent?) {
        if (targetIntent == null) return
        if (targetIntent.action == ACTION_QUICK_NOTE) {
            quickNoteTriggerKey++
        }
        val openId = targetIntent.getLongExtra("open_note_id", -1L)
        if (openId > 0L) {
            targetIntent.removeExtra("open_note_id")
            pendingOpenNoteId = openId
            pendingOpenNoteTrigger++
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntentExtras(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = NotesDb(this)
        prefs = AppPrefs(this)
        ReminderReceiver.ensureChannel(this)
        setQuickShadeTileState(prefs.quickShadeTileEnabled)
        TagNoteWidgetProvider.updateAllWidgets(this)
        consumeIntentExtras(intent)

        setContent {
            var dark by remember { mutableStateOf(prefs.darkTheme) }
            var refreshKey by remember { mutableIntStateOf(0) }
            var wallpaperVersion by remember { mutableIntStateOf(0) }
            var autoBackupEnabled by remember { mutableStateOf(prefs.autoBackupEnabled) }
            var quickShadeEnabled by remember { mutableStateOf(prefs.quickShadeTileEnabled) }
            var mainFilterEnabled by remember { mutableStateOf(prefs.mainScreenFilterEnabled) }
            var autoBackupUriStr by remember { mutableStateOf(prefs.autoBackupUri) }
            var wallpaperDim by remember { mutableFloatStateOf(prefs.wallpaperDim) }

            fun performAutoBackup() {
                if (!prefs.autoBackupEnabled) return
                val uriString = prefs.autoBackupUri ?: return
                try {
                    val uri = Uri.parse(uriString)
                    val json = db.exportJson()
                    contentResolver.openOutputStream(uri, "wt")?.bufferedWriter()?.use { it.write(json) }
                        ?: contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(json) }
                } catch (_: Exception) { }
            }

            onImportedCallback = {
                refreshKey++
                performAutoBackup()
            }
            onWallpaperChangedCallback = { wallpaperVersion++ }
            onAutoBackupUriSelectedCallback = { uri ->
                autoBackupUriStr = uri.toString()
                autoBackupEnabled = true
                performAutoBackup()
                Toast.makeText(this, "Автобэкап включён с перезаписью файла", Toast.LENGTH_SHORT).show()
            }

            val wallpaperBitmap: ImageBitmap? = remember(wallpaperVersion) {
                val path = prefs.wallpaperPath
                if (path != null && File(path).exists()) {
                    BitmapFactory.decodeFile(path)?.asImageBitmap()
                } else null
            }

            val baseScheme = if (dark) {
                darkColorScheme(
                    background = Color(0xFF0F1115),
                    onBackground = Color(0xFFF3F4F6),
                    surface = Color(0xFF171A21),
                    onSurface = Color(0xFFF3F4F6),
                    surfaceVariant = Color(0xFF222630),
                    onSurfaceVariant = Color(0xFFD0D6E0),
                    outlineVariant = Color(0xFF3A4150)
                )
            } else lightColorScheme()

            val appScheme = if (wallpaperBitmap != null) {
                baseScheme.copy(
                    background = Color.Transparent,
                    surface = baseScheme.surface.copy(alpha = if (dark) 0.72f else 0.82f)
                )
            } else baseScheme

            MaterialTheme(colorScheme = appScheme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(if (dark) Color(0xFF0F1115) else Color(0xFFF7F8FA))
                ) {
                    if (wallpaperBitmap != null) {
                        Image(
                            bitmap = wallpaperBitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    (if (dark) Color.Black else Color.White).copy(alpha = wallpaperDim)
                                )
                        )
                    }

                    TagNoteApp(
                        db = db,
                        prefs = prefs,
                        quickNoteTriggerKey = quickNoteTriggerKey,
                        quickShadeEnabled = quickShadeEnabled,
                        onToggleQuickShade = { enabled ->
                            prefs.quickShadeTileEnabled = enabled
                            quickShadeEnabled = enabled
                            setQuickShadeTileState(enabled)
                            Toast.makeText(
                                this@MainActivity,
                                if (enabled) "Плитка «Новая заметка» включена в шторке" else "Плитка в шторке отключена",
                                Toast.LENGTH_SHORT
                            ).show()
                        },
                        mainFilterEnabled = mainFilterEnabled,
                        onToggleMainFilter = { enabled ->
                            prefs.mainScreenFilterEnabled = enabled
                            mainFilterEnabled = enabled
                        },
                        dark = dark,
                        hasWallpaper = wallpaperBitmap != null,
                        wallpaperDim = wallpaperDim,
                        onWallpaperDimChange = {
                            wallpaperDim = it
                            prefs.wallpaperDim = it
                        },
                        onPickWallpaper = { pickWallpaperLauncher.launch("image/*") },
                        onClearWallpaper = {
                            prefs.wallpaperPath?.let { File(it).delete() }
                            prefs.wallpaperPath = null
                            wallpaperVersion++
                            Toast.makeText(this@MainActivity, "Фоновая картинка убрана", Toast.LENGTH_SHORT).show()
                        },
                        onPickNoteImage = { callback ->
                            onNoteImagePickedCallback = callback
                            pickNoteImageLauncher.launch("image/*")
                        },
                        onRequestAudioPermission = { callback ->
                            onAudioPermissionResultCallback = callback
                            audioPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                        },
                        autoBackupEnabled = autoBackupEnabled,
                        autoBackupFileName = autoBackupUriStr?.let { Uri.parse(it).lastPathSegment } ?: "Не выбран",
                        onToggleAutoBackup = { enabled ->
                            if (enabled) {
                                if (prefs.autoBackupUri != null) {
                                    prefs.autoBackupEnabled = true
                                    autoBackupEnabled = true
                                    performAutoBackup()
                                } else {
                                    autoBackupCreateLauncher.launch("TagNote-auto-backup.json")
                                }
                            } else {
                                prefs.autoBackupEnabled = false
                                autoBackupEnabled = false
                            }
                        },
                        onChooseAutoBackupFile = {
                            autoBackupCreateLauncher.launch("TagNote-auto-backup.json")
                        },
                        onDataChanged = { performAutoBackup() },
                        onRequestNotificationPermission = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                if (ContextCompat.checkSelfPermission(
                                        this@MainActivity,
                                        Manifest.permission.POST_NOTIFICATIONS
                                    ) != PackageManager.PERMISSION_GRANTED
                                ) {
                                    notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            }
                        },
                        toggleTheme = {
                            dark = !dark
                            prefs.darkTheme = dark
                        },
                        openNoteId = pendingOpenNoteId,
                        openNoteTrigger = pendingOpenNoteTrigger,
                        onExport = {
                            exportText = db.exportJson()
                            exportLauncher.launch("TagNote-backup-${System.currentTimeMillis()}.json")
                        },
                        onImport = { importLauncher.launch(arrayOf("application/json", "text/*")) },
                        onExportZip = {
                            exportZipBytes = db.exportZipBytes(includeMedia = true)
                            exportZipLauncher.launch("TagNote-backup-${System.currentTimeMillis()}.zip")
                        },
                        onImportZip = {
                            importZipLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*"))
                        },
                        refreshKey = refreshKey
                    )
                }
            }
        }
    }
}

@Composable
fun TagNoteApp(
    db: NotesDb,
    prefs: AppPrefs,
    quickNoteTriggerKey: Int,
    quickShadeEnabled: Boolean,
    onToggleQuickShade: (Boolean) -> Unit,
    mainFilterEnabled: Boolean,
    onToggleMainFilter: (Boolean) -> Unit,
    dark: Boolean,
    hasWallpaper: Boolean,
    wallpaperDim: Float,
    onWallpaperDimChange: (Float) -> Unit,
    onPickWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
    onPickNoteImage: ((String) -> Unit) -> Unit,
    onRequestAudioPermission: ((Boolean) -> Unit) -> Unit,
    autoBackupEnabled: Boolean,
    autoBackupFileName: String,
    onToggleAutoBackup: (Boolean) -> Unit,
    onChooseAutoBackupFile: () -> Unit,
    onDataChanged: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    toggleTheme: () -> Unit,
    openNoteId: Long,
    openNoteTrigger: Int,
    onExport: () -> Unit,
    onImport: () -> Unit,
    onExportZip: () -> Unit,
    onImportZip: () -> Unit,
    refreshKey: Int
) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(db.all()) }
    var trashedNotes by remember { mutableStateOf(db.trashed()) }
    var search by remember { mutableStateOf("") }

    // Расширенный фильтр по тегам: несколько тегов, режим И / ИЛИ и фильтр «Без тегов»
    var selectedTags by remember { mutableStateOf<List<String>>(emptyList()) }
    var matchAllTags by remember { mutableStateOf(false) } // false = ИЛИ, true = И
    var untaggedOnly by remember { mutableStateOf(false) }
    var openedFromTagsList by remember { mutableStateOf(false) }

    var editing by remember { mutableStateOf<Note?>(null) }
    var editorValue by remember { mutableStateOf(TextFieldValue("")) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var editorPinned by remember { mutableStateOf(false) }
    var editorReminderAt by remember { mutableStateOf<Long?>(null) }
    var editorImagePaths by remember { mutableStateOf<List<String>>(emptyList()) }
    var editorAudioPath by remember { mutableStateOf<String?>(null) }

    // Состояние записи голоса с таймером
    var isRecording by remember { mutableStateOf(false) }
    var recordingElapsedMs by remember { mutableIntStateOf(0) }
    var mediaRecorder by remember { mutableStateOf<MediaRecorder?>(null) }
    var activeAudioFile by remember { mutableStateOf<File?>(null) }

    // Состояние воспроизведения голоса с прогрессом и перемоткой
    var playingAudioPath by remember { mutableStateOf<String?>(null) }
    var isPausedAudio by remember { mutableStateOf(false) }
    var audioPositionMs by remember { mutableIntStateOf(0) }
    var audioDurationMs by remember { mutableIntStateOf(0) }
    var mediaPlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    // Полноэкранный просмотрщик нескольких картинок
    var fullscreenGallery by remember { mutableStateOf<Pair<List<String>, Int>?>(null) }

    // Экраны и диалоги
    var menuOpen by remember { mutableStateOf(false) }
    var manageTags by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var tagSearch by remember { mutableStateOf("") }
    var sortTagsByCount by remember { mutableStateOf(true) }
    var showSettings by remember { mutableStateOf(false) }
    var showTrash by remember { mutableStateOf(false) }
    var tagToEdit by remember { mutableStateOf<String?>(null) }
    var tagName by remember { mutableStateOf("") }
    var savedStatus by remember { mutableStateOf("На устройстве") }
    var holidayMode by remember { mutableStateOf(false) }
    var logoTapCount by remember { mutableIntStateOf(0) }
    var lastLogoTapAt by remember { mutableLongStateOf(0L) }
    val holidayTransition = rememberInfiniteTransition(label = "holiday-snow")
    val snowPhase by holidayTransition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(animation = tween(9000, easing = LinearEasing), repeatMode = RepeatMode.Restart),
        label = "snow-phase"
    )
    var notePendingDelete by remember { mutableStateOf<Note?>(null) }

    val primaryTextColor = if (dark) Color(0xFFF3F4F6) else MaterialTheme.colorScheme.onBackground
    val secondaryTextColor = if (dark) Color(0xFFD0D6E0) else MaterialTheme.colorScheme.onSurfaceVariant

    fun hasActiveFilter(): Boolean = selectedTags.isNotEmpty() || untaggedOnly

    fun clearAllFilters() {
        selectedTags = emptyList()
        untaggedOnly = false
        openedFromTagsList = false
    }

    fun toggleTagFilter(tag: String, fromTagsScreen: Boolean = false) {
        val norm = tag.lowercase()
        untaggedOnly = false
        selectedTags = if (norm in selectedTags) {
            selectedTags - norm
        } else {
            selectedTags + norm
        }
        if (fromTagsScreen && selectedTags.isNotEmpty()) {
            openedFromTagsList = true
        }
    }

    fun stopPlayback() {
        try {
            mediaPlayer?.stop()
            mediaPlayer?.release()
        } catch (_: Exception) { }
        mediaPlayer = null
        playingAudioPath = null
        isPausedAudio = false
        audioPositionMs = 0
        audioDurationMs = 0
    }

    fun pausePlayback() {
        try {
            if (mediaPlayer?.isPlaying == true) {
                mediaPlayer?.pause()
                audioPositionMs = mediaPlayer?.currentPosition ?: audioPositionMs
                isPausedAudio = true
            }
        } catch (_: Exception) { }
    }

    fun togglePlayAudio(path: String) {
        if (!File(path).exists()) {
            Toast.makeText(context, "Аудиофайл не найден", Toast.LENGTH_SHORT).show()
            return
        }
        if (playingAudioPath == path) {
            if (isPausedAudio) {
                try {
                    mediaPlayer?.start()
                    isPausedAudio = false
                } catch (_: Exception) {
                    stopPlayback()
                }
            } else {
                pausePlayback()
            }
            return
        }
        stopPlayback()
        try {
            val probed = probeAudioDurationMs(path)
            val mp = MediaPlayer().apply {
                setDataSource(path)
                prepare()
                setOnCompletionListener {
                    stopPlayback()
                }
                start()
            }
            mediaPlayer = mp
            playingAudioPath = path
            isPausedAudio = false
            audioPositionMs = 0
            audioDurationMs = if (mp.duration > 0) mp.duration else probed
        } catch (e: Exception) {
            stopPlayback()
            Toast.makeText(context, "Не удалось воспроизвести: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun seekAudio(targetMs: Int) {
        val mp = mediaPlayer ?: return
        val clamped = targetMs.coerceIn(0, audioDurationMs.coerceAtLeast(0))
        try {
            mp.seekTo(clamped)
            audioPositionMs = clamped
        } catch (_: Exception) { }
    }

    LaunchedEffect(playingAudioPath, isPausedAudio) {
        while (playingAudioPath != null) {
            val mp = mediaPlayer
            if (mp != null && !isPausedAudio) {
                try {
                    if (mp.isPlaying) {
                        audioPositionMs = mp.currentPosition
                        if (mp.duration > 0) audioDurationMs = mp.duration
                    }
                } catch (_: Exception) { }
            }
            delay(250L)
        }
    }

    LaunchedEffect(isRecording) {
        if (isRecording) {
            recordingElapsedMs = 0
            val start = System.currentTimeMillis()
            while (isRecording) {
                recordingElapsedMs = (System.currentTimeMillis() - start).toInt().coerceAtLeast(0)
                delay(250L)
            }
        } else {
            recordingElapsedMs = 0
        }
    }

    fun startVoiceRecording() {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            onRequestAudioPermission { granted ->
                if (!granted) {
                    Toast.makeText(context, "Нужно разрешение на микрофон для записи голоса", Toast.LENGTH_SHORT).show()
                }
            }
            return
        }
        stopPlayback()
        try {
            val voiceDir = File(context.filesDir, "voice_notes").apply { mkdirs() }
            val outFile = File(voiceDir, "voice_${System.currentTimeMillis()}.m4a")
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                @Suppress("DEPRECATION")
                MediaRecorder()
            }.apply {
                setAudioSource(MediaRecorder.AudioSource.MIC)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(128000)
                setAudioSamplingRate(44100)
                setOutputFile(outFile.absolutePath)
                prepare()
                start()
            }
            mediaRecorder = recorder
            activeAudioFile = outFile
            isRecording = true
        } catch (e: Exception) {
            isRecording = false
            mediaRecorder = null
            Toast.makeText(context, "Ошибка записи голоса: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun stopVoiceRecording() {
        try {
            mediaRecorder?.stop()
        } catch (_: Exception) { }
        try {
            mediaRecorder?.release()
        } catch (_: Exception) { }
        mediaRecorder = null
        isRecording = false
        val file = activeAudioFile
        activeAudioFile = null
        if (file != null && file.exists() && file.length() > 0L) {
            if (editorAudioPath != null && editorAudioPath != file.absolutePath) {
                File(editorAudioPath!!).delete()
            }
            editorAudioPath = file.absolutePath
            Toast.makeText(context, "Голосовая заметка сохранена", Toast.LENGTH_SHORT).show()
        } else {
            file?.delete()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            stopPlayback()
            try {
                mediaRecorder?.release()
            } catch (_: Exception) { }
        }
    }

    fun refresh(triggerBackup: Boolean = false) {
        notes = db.all()
        trashedNotes = db.trashed()
        TagNoteWidgetProvider.updateAllWidgets(context)
        if (triggerBackup) onDataChanged()
    }

    LaunchedEffect(refreshKey) { refresh(false) }

    LaunchedEffect(openNoteTrigger) {
        if (openNoteTrigger > 0 && openNoteId > 0L) {
            val found = db.all().firstOrNull { it.id == openNoteId }
            if (found != null) {
                stopPlayback()
                showSettings = false
                showTrash = false
                showTags = false
                editing = found
                editorValue = TextFieldValue(found.text, TextRange(found.text.length))
                editorId = found.id
                editorPinned = found.pinned
                editorReminderAt = found.reminderAt
                editorImagePaths = found.imagePaths
                editorAudioPath = found.audioPath
                savedStatus = "Напоминание"
            }
        }
    }

    LaunchedEffect(quickNoteTriggerKey) {
        if (quickNoteTriggerKey > 0) {
            stopPlayback()
            showSettings = false
            showTrash = false
            showTags = false
            val initial = if (selectedTags.isNotEmpty()) selectedTags.joinToString(" ") + " " else ""
            editing = Note(-1, "", System.currentTimeMillis(), false, null, emptyList(), null)
            editorValue = TextFieldValue(initial, TextRange(initial.length))
            editorId = null
            editorPinned = false
            editorReminderAt = null
            editorImagePaths = emptyList()
            editorAudioPath = null
            savedStatus = "Быстрая заметка"
        }
    }

    fun hasNoteContent(): Boolean {
        return editorValue.text.isNotBlank() || editorImagePaths.isNotEmpty() || editorAudioPath != null
    }

    LaunchedEffect(editing, editorValue.text, editorPinned, editorReminderAt, editorImagePaths, editorAudioPath) {
        if (editing != null && hasNoteContent()) {
            savedStatus = "Сохранение…"
            delay(650)
            val savedId = db.save(
                id = editorId,
                text = editorValue.text,
                pinned = editorPinned,
                reminderAt = editorReminderAt,
                imagePaths = editorImagePaths,
                audioPath = editorAudioPath
            )
            editorId = savedId
            if (editorReminderAt != null && editorReminderAt!! > System.currentTimeMillis()) {
                ReminderReceiver.scheduleReminder(context, savedId, editorValue.text.trim().ifEmpty { "Голосовая/медиа заметка" }, editorReminderAt!!)
            } else {
                ReminderReceiver.cancelReminder(context, savedId)
            }
            refresh(triggerBackup = true)
            savedStatus = "Сохранено"
        }
    }

    fun closeEditor() {
        if (isRecording) stopVoiceRecording()
        stopPlayback()
        if (hasNoteContent()) {
            val savedId = db.save(
                id = editorId,
                text = editorValue.text,
                pinned = editorPinned,
                reminderAt = editorReminderAt,
                imagePaths = editorImagePaths,
                audioPath = editorAudioPath
            )
            editorId = savedId
            if (editorReminderAt != null && editorReminderAt!! > System.currentTimeMillis()) {
                ReminderReceiver.scheduleReminder(context, savedId, editorValue.text.trim().ifEmpty { "Голосовая/медиа заметка" }, editorReminderAt!!)
            } else {
                ReminderReceiver.cancelReminder(context, savedId)
            }
            refresh(triggerBackup = true)
        } else if (editorId != null) {
            ReminderReceiver.cancelReminder(context, editorId!!)
            db.deletePermanently(editorId!!)
            refresh(triggerBackup = true)
        }
        editing = null
        editorId = null
        editorPinned = false
        editorReminderAt = null
        editorImagePaths = emptyList()
        editorAudioPath = null
        savedStatus = "На устройстве"
    }

    fun pickDateTimeForReminder() {
        onRequestNotificationPermission()
        val cal = Calendar.getInstance().apply {
            timeInMillis = editorReminderAt ?: (System.currentTimeMillis() + 3600_000L)
        }
        DatePickerDialog(
            context,
            { _, year, month, dayOfMonth ->
                TimePickerDialog(
                    context,
                    { _, hourOfDay, minute ->
                        val chosen = Calendar.getInstance().apply {
                            set(Calendar.YEAR, year)
                            set(Calendar.MONTH, month)
                            set(Calendar.DAY_OF_MONTH, dayOfMonth)
                            set(Calendar.HOUR_OF_DAY, hourOfDay)
                            set(Calendar.MINUTE, minute)
                            set(Calendar.SECOND, 0)
                            set(Calendar.MILLISECOND, 0)
                        }.timeInMillis
                        if (chosen <= System.currentTimeMillis()) {
                            Toast.makeText(context, "Выберите время в будущем", Toast.LENGTH_SHORT).show()
                        } else {
                            editorReminderAt = chosen
                        }
                    },
                    cal.get(Calendar.HOUR_OF_DAY),
                    cal.get(Calendar.MINUTE),
                    true
                ).show()
            },
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH),
            cal.get(Calendar.DAY_OF_MONTH)
        ).apply {
            datePicker.minDate = System.currentTimeMillis() - 1000L
        }.show()
    }

    // Полноэкранный просмотрщик нескольких картинок с переключением и пинч-зумом
    if (fullscreenGallery != null) {
        val (galleryPaths, startIndex) = fullscreenGallery!!
        var currentIdx by remember(galleryPaths, startIndex) {
            mutableIntStateOf(startIndex.coerceIn(0, (galleryPaths.size - 1).coerceAtLeast(0)))
        }
        val currentPath = galleryPaths.getOrNull(currentIdx)
        val fullBitmap: ImageBitmap? = remember(currentPath) {
            if (currentPath != null && File(currentPath).exists()) BitmapFactory.decodeFile(currentPath)?.asImageBitmap() else null
        }
        var scale by remember(currentPath) { mutableFloatStateOf(1f) }
        var pan by remember(currentPath) { mutableStateOf(Offset.Zero) }

        BackHandler { fullscreenGallery = null }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            if (fullBitmap != null) {
                Image(
                    bitmap = fullBitmap,
                    contentDescription = "Полноэкранное фото",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(currentPath) {
                            detectTransformGestures { _, panChange, zoomChange, _ ->
                                val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                                scale = nextScale
                                pan = if (nextScale > 1f) {
                                    pan + panChange
                                } else {
                                    Offset.Zero
                                }
                            }
                        }
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = pan.x,
                            translationY = pan.y
                        )
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (galleryPaths.size > 1) "${currentIdx + 1} / ${galleryPaths.size}" else "",
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(start = 8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (scale > 1.05f) {
                        TextButton(onClick = {
                            scale = 1f
                            pan = Offset.Zero
                        }) {
                            Text("Сбросить масштаб", color = Color.White)
                        }
                    }
                    IconButton(
                        onClick = { fullscreenGallery = null },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(50))
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Закрыть просмотр", tint = Color.White)
                    }
                }
            }

            if (galleryPaths.size > 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.BottomCenter)
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            currentIdx = (currentIdx - 1 + galleryPaths.size) % galleryPaths.size
                            scale = 1f
                            pan = Offset.Zero
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                    ) {
                        Icon(Icons.Default.ArrowBackIosNew, contentDescription = "Назад", tint = Color.White)
                    }
                    IconButton(
                        onClick = {
                            currentIdx = (currentIdx + 1) % galleryPaths.size
                            scale = 1f
                            pan = Offset.Zero
                        },
                        modifier = Modifier.background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                    ) {
                        Icon(Icons.Default.ArrowForwardIos, contentDescription = "Далее", tint = Color.White)
                    }
                }
            }
        }
        return
    }

    var customTags by remember { mutableStateOf(prefs.customTags) }
    var showAddTagDialog by remember { mutableStateOf(false) }
    var newTagInput by remember { mutableStateOf("") }

    fun saveCustomTags(updated: List<String>) {
        val clean: List<String> = updated
            .map { item: String -> item.trim().lowercase() }
            .filter { item: String -> item.isNotEmpty() }
            .distinct()
            .sorted()
        customTags = clean
        prefs.customTags = clean
    }

    val allKnownTags = remember(notes, customTags) {
        val combined: List<String> = notes.flatMap { n -> n.tags() } + customTags
        combined
            .map { tagStr: String -> tagStr.trim().lowercase() }
            .filter { tagStr: String -> tagStr.isNotEmpty() }
            .distinct()
            .sorted()
    }

    if (notePendingDelete != null) {
        val target = notePendingDelete!!
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text("удалить заметку?") },
            text = {
                Text(
                    text = target.text.ifBlank { "Медиа-заметка" },
                    maxLines = 4,
                    color = secondaryTextColor
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    if (playingAudioPath == target.audioPath) stopPlayback()
                    ReminderReceiver.cancelReminder(context, target.id)
                    db.moveToTrash(target.id)
                    if (editorId == target.id) {
                        editing = null
                        editorId = null
                        editorPinned = false
                        editorReminderAt = null
                        editorImagePaths = emptyList()
                        editorAudioPath = null
                    }
                    notePendingDelete = null
                    refresh(triggerBackup = true)
                    Toast.makeText(context, "Перемещено в корзину", Toast.LENGTH_SHORT).show()
                }) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { notePendingDelete = null }) {
                    Text("Отмена")
                }
            }
        )
    }

    if (tagToEdit != null) {
        AlertDialog(
            onDismissRequest = { tagToEdit = null },
            title = { Text("Изменить тег") },
            text = {
                Column {
                    Text("Переименуйте тег или оставьте поле пустым, чтобы удалить его из заметок.")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = tagName, onValueChange = { tagName = it.removePrefix("#") },
                        label = { Text("Новое имя тега") }, singleLine = true,
                        prefix = { Text("#") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val oldFull: String = tagToEdit!!
                    val clean: String = tagName.trim().removePrefix("#").replace(Regex("""[^\p{L}\p{N}_-]"""), "")
                    val newFull: String? = if (clean.isNotBlank()) "#${clean.lowercase()}" else null
                    db.replaceTag(oldFull, newFull)
                    val updatedCustom = mutableListOf<String>()
                    for (existing in customTags) {
                        if (existing != oldFull) updatedCustom.add(existing)
                    }
                    if (newFull != null && newFull !in updatedCustom) {
                        updatedCustom.add(newFull)
                    }
                    saveCustomTags(updatedCustom)
                    tagToEdit = null
                    refresh(triggerBackup = true)
                    clearAllFilters()
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { tagToEdit = null }) { Text("Отмена") } }
        )
    }


    if (showAddTagDialog) {
        AlertDialog(
            onDismissRequest = { showAddTagDialog = false },
            title = { Text("Добавить тег") },
            text = {
                Column {
                    Text("Введите имя тега — он появится в списке тегов, чтобы его можно было сразу подставить в заметку.")
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = newTagInput,
                        onValueChange = { raw ->
                            newTagInput = raw.removePrefix("#").replace(Regex("""[^\p{L}\p{N}_-]"""), "")
                        },
                        label = { Text("Имя тега") },
                        singleLine = true,
                        prefix = { Text("#") }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val cleaned = newTagInput.trim().removePrefix("#").replace(Regex("""[^\p{L}\p{N}_-]"""), "")
                    if (cleaned.isNotEmpty()) {
                        val fullTag = "#${cleaned.lowercase()}"
                        saveCustomTags(customTags + fullTag)
                        newTagInput = ""
                        showAddTagDialog = false
                        Toast.makeText(context, "Тег $fullTag добавлен", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Добавить")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    newTagInput = ""
                    showAddTagDialog = false
                }) {
                    Text("Отмена")
                }
            }
        )
    }


    if (manageTags) {
        val currentTags = notes.flatMap { it.tags() }.distinct().sorted()
        AlertDialog(
            onDismissRequest = { manageTags = false },
            title = { Text("Управление тегами") },
            text = {
                if (currentTags.isEmpty()) Text("Пока нет тегов. Добавьте #тег в любую заметку.")
                else LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    items(currentTags) { tag ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(tag, Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
                            TextButton(onClick = {
                                tagName = tag.removePrefix("#")
                                tagToEdit = tag
                                manageTags = false
                            }) { Text("Изменить") }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { manageTags = false }) { Text("Готово") } }
        )
    }


    // Пошаговый свайп назад:
    // 1) При активном фильтре -> возврат в «Все теги» (если заходили оттуда) или сброс фильтра на общую ленту
    BackHandler(enabled = editing == null && !showSettings && !showTrash && !showTags && hasActiveFilter()) {
        val wasFromTags = openedFromTagsList
        clearAllFilters()
        if (wasFromTags) {
            showTags = true
        }
    }

    // 2) Из экрана «Все теги» -> на главную
    BackHandler(enabled = editing == null && !showSettings && !showTrash && showTags) {
        showTags = false
        openedFromTagsList = false
    }

    // 3) Из экрана «Корзина» -> назад
    BackHandler(enabled = editing == null && !showSettings && showTrash) {
        stopPlayback()
        showTrash = false
    }

    // 4) Из экрана «Настройки» -> назад
    BackHandler(enabled = editing == null && showSettings) {
        showSettings = false
    }

    if (showTrash) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            topBar = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        stopPlayback()
                        showTrash = false
                    }) { Text("← Назад", color = primaryTextColor) }
                    Text("Корзина", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = primaryTextColor)
                    Spacer(Modifier.weight(1f))
                    if (trashedNotes.isNotEmpty()) {
                        TextButton(onClick = {
                            stopPlayback()
                            db.emptyTrash()
                            refresh(triggerBackup = true)
                            Toast.makeText(context, "Корзина очищена", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Очистить", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        ) { trashPadding ->
            if (trashedNotes.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(trashPadding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = secondaryTextColor)
                    Spacer(Modifier.height(12.dp))
                    Text("Корзина пуста", style = MaterialTheme.typography.titleMedium, color = primaryTextColor)
                    Text("Удалённые свайпом заметки попадают сюда и могут быть восстановлены.", color = secondaryTextColor)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(trashPadding).padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(trashedNotes, key = { it.id }) { note ->
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            shape = RoundedCornerShape(18.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                                Text(
                                    text = highlightHashtags(note.text.ifBlank { "Медиа-заметка" }, MaterialTheme.colorScheme.primary),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = primaryTextColor
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    text = "Удалено: " + SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(note.deletedAt ?: note.updatedAt)),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = secondaryTextColor
                                )
                                Spacer(Modifier.height(10.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            db.restoreFromTrash(note.id)
                                            refresh(triggerBackup = true)
                                            Toast.makeText(context, "Заметка восстановлена", Toast.LENGTH_SHORT).show()
                                        }
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Восстановить")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (playingAudioPath == note.audioPath) stopPlayback()
                                            db.deletePermanently(note.id)
                                            refresh(triggerBackup = true)
                                        }
                                    ) {
                                        Text("Удалить навсегда", color = MaterialTheme.colorScheme.error)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    if (showSettings) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            topBar = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showSettings = false }) { Text("← Назад", color = primaryTextColor) }
                    Text("Настройки", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = primaryTextColor)
                }
            }
        ) { settingsPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(settingsPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("ВНЕШНИЙ ВИД", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Фон приложения (своя картинка)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = primaryTextColor)
                                Text(
                                    if (hasWallpaper) "Установлено изображение из памяти устройства" else "Используется стандартный однотонный фон",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextColor
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onPickWallpaper) {
                                Text(if (hasWallpaper) "Изменить картинку" else "Выбрать из памяти")
                            }
                            if (hasWallpaper) {
                                OutlinedButton(onClick = onClearWallpaper) {
                                    Text("Сбросить", color = primaryTextColor)
                                }
                            }
                        }
                        if (hasWallpaper) {
                            Text(
                                "Затемнение фона для читаемости текста: ${(wallpaperDim * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = secondaryTextColor
                            )
                            Slider(
                                value = wallpaperDim,
                                onValueChange = onWallpaperDimChange,
                                valueRange = 0.15f..0.85f
                            )
                        }
                    }
                }

                Text("РЕЗЕРВНОЕ КОПИРОВАНИЕ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Автоматическая резервная копия", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = primaryTextColor)
                                Text(
                                    "При каждом изменении заметок перезаписывать единый JSON-файл в памяти смартфона.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextColor
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = autoBackupEnabled,
                                onCheckedChange = onToggleAutoBackup
                            )
                        }
                        if (autoBackupEnabled) {
                            Text(
                                "Файл автокопии: $autoBackupFileName",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                            OutlinedButton(onClick = onChooseAutoBackupFile) {
                                Text("Выбрать другой файл для перезаписи", color = primaryTextColor)
                            }
                        }
                    }
                }

                Text("БЫСТРЫЙ ДОСТУП", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Быстрая заметка из шторки", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = primaryTextColor)
                                Text(
                                    "Включает плитку «Новая заметка» в шторке быстрых настроек Android. После включения добавьте её кнопкой редактирования в шторке.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextColor
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = quickShadeEnabled,
                                onCheckedChange = onToggleQuickShade
                            )
                        }
                    }
                }

                Text("ПОВЕДЕНИЕ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Фильтр тегов на главном экране", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = primaryTextColor)
                                Text(
                                    "Показывает быстрые чипы тегов и «Без тегов» прямо под строкой поиска на главной.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = secondaryTextColor
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = mainFilterEnabled,
                                onCheckedChange = onToggleMainFilter
                            )
                        }
                    }
                }

                Card(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Тёмная тема оформления", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, color = primaryTextColor)
                            Switch(checked = dark, onCheckedChange = { toggleTheme() })
                        }
                    }
                }

                Text("ДАННЫЕ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Card(
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Импорт / Экспорт",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = primaryTextColor
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                                Text("Экспорт JSON", color = primaryTextColor, maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
                                Text("Импорт JSON", color = primaryTextColor, maxLines = 1, softWrap = false)
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onExportZip, modifier = Modifier.weight(1f)) {
                                Text("Экспорт ZIP", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = onImportZip, modifier = Modifier.weight(1f)) {
                                Text("Импорт ZIP", color = primaryTextColor, maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Экран редактора заметки (текст + несколько картинок + голосовая заметка + напоминание)
    if (editing != null) {
        BackHandler { closeEditor() }
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (editorValue.text.isEmpty() && editorImagePaths.isEmpty() && editorAudioPath == null) {
                focusRequester.requestFocus()
            }
        }

        val cursor = editorValue.selection.start.coerceIn(0, editorValue.text.length)
        val textBeforeCursor = editorValue.text.substring(0, cursor)
        val activeTagMatch = Regex("""(?:^|\s)(#[\p{L}\p{N}_-]*)$""").find(textBeforeCursor)
        val activePrefix = activeTagMatch?.groupValues?.get(1)?.lowercase()
        val suggestions = remember(activePrefix, allKnownTags) {
            if (activePrefix == null) emptyList()
            else allKnownTags.filter { it.startsWith(activePrefix) && it != activePrefix }.take(10)
        }

        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 18.dp, vertical = 10.dp)
                .drawWithContent {
                    drawContent()
                    if (holidayMode) {
                        val w = size.width
                        val h = size.height
                        for (i in 0 until 44) {
                            val x = ((i * 67f) % w)
                            val speed = 0.55f + (i % 5) * 0.13f
                            val y = ((snowPhase * h * speed + i * 53f) % h)
                            drawCircle(Color.White.copy(alpha = 0.5f), 1.6f + (i % 3) * 0.6f, Offset(x, y))
                        }
                    }
                }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                    .padding(horizontal = 7.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = { closeEditor() }) { Text("Готово", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold) }
                Spacer(Modifier.weight(1f))
                IconButton(
                    modifier = Modifier.padding(horizontal = 4.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
                    onClick = {
                    onPickNoteImage { newPath ->
                        if (newPath !in editorImagePaths) {
                            editorImagePaths = editorImagePaths + newPath
                        }
                    }
                }) {
                    Icon(
                        imageVector = Icons.Default.Image,
                        contentDescription = "Добавить картинку",
                        tint = if (editorImagePaths.isNotEmpty()) MaterialTheme.colorScheme.primary else primaryTextColor
                    )
                }
                IconButton(
                    modifier = Modifier.padding(horizontal = 4.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
                    onClick = { if (isRecording) stopVoiceRecording() else startVoiceRecording() }
                ) {
                    Icon(
                        imageVector = if (isRecording) Icons.Default.Stop else Icons.Default.Mic,
                        contentDescription = if (isRecording) "Остановить запись" else "Голосовая заметка",
                        tint = if (isRecording) MaterialTheme.colorScheme.error else if (editorAudioPath != null) MaterialTheme.colorScheme.primary else primaryTextColor
                    )
                }
                IconButton(
                    modifier = Modifier.padding(horizontal = 4.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
                    onClick = { pickDateTimeForReminder() }
                ) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = "Напоминание",
                        tint = if (editorReminderAt != null) MaterialTheme.colorScheme.primary else primaryTextColor
                    )
                }
                IconButton(
                    modifier = Modifier.padding(horizontal = 4.dp).background(MaterialTheme.colorScheme.surface, RoundedCornerShape(12.dp)),
                    onClick = {
                    editorPinned = !editorPinned
                    if (editorId != null) {
                        db.setPinned(editorId!!, editorPinned)
                        refresh(triggerBackup = true)
                    }
                }) {
                    Icon(
                        if (editorPinned) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Закрепить заметку",
                        tint = if (editorPinned) MaterialTheme.colorScheme.primary else primaryTextColor
                    )
                }
                if (editorId != null) {
                    TextButton(onClick = {
                        if (isRecording) stopVoiceRecording()
                        stopPlayback()
                        ReminderReceiver.cancelReminder(context, editorId!!)
                        db.moveToTrash(editorId!!)
                        refresh(triggerBackup = true)
                        editing = null
                        editorId = null
                        editorPinned = false
                        editorReminderAt = null
                        editorImagePaths = emptyList()
                        editorAudioPath = null
                        savedStatus = "На устройстве"
                        Toast.makeText(context, "Перемещено в корзину", Toast.LENGTH_SHORT).show()
                    }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
                }
            }

            if (isRecording) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Mic, contentDescription = null, tint = MaterialTheme.colorScheme.onErrorContainer)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Запись • ${formatDuration(recordingElapsedMs)}",
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { stopVoiceRecording() }) {
                            Text("Стоп", color = MaterialTheme.colorScheme.onErrorContainer, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (editorAudioPath != null && File(editorAudioPath!!).exists()) {
                val audPath = editorAudioPath!!
                val isCurrent = playingAudioPath == audPath
                val isPlayingCurrent = isCurrent && !isPausedAudio
                val totalMs = remember(audPath, audioDurationMs, isCurrent) {
                    if (isCurrent && audioDurationMs > 0) audioDurationMs else probeAudioDurationMs(audPath)
                }
                val currentPos = if (isCurrent) audioPositionMs else 0

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { togglePlayAudio(audPath) }) {
                                Icon(
                                    imageVector = if (isPlayingCurrent) Icons.Default.Pause else Icons.Default.PlayArrow,
                                    contentDescription = if (isPlayingCurrent) "Пауза" else "Прослушать",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            Text(
                                text = "${formatDuration(currentPos)} / ${formatDuration(totalMs)}",
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryTextColor,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                if (playingAudioPath == audPath) stopPlayback()
                                File(audPath).delete()
                                editorAudioPath = null
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Удалить голос", tint = secondaryTextColor)
                            }
                        }
                        if (totalMs > 0) {
                            Slider(
                                value = currentPos.toFloat().coerceIn(0f, totalMs.toFloat()),
                                onValueChange = { newVal ->
                                    if (!isCurrent) togglePlayAudio(audPath)
                                    seekAudio(newVal.toInt())
                                },
                                valueRange = 0f..totalMs.coerceAtLeast(1).toFloat(),
                                modifier = Modifier.height(24.dp)
                            )
                        }
                    }
                }
            }

            // Полоса прикреплённых картинок (несколько фото в одной заметке)
            val validEditorImages = editorImagePaths.filter { File(it).exists() }
            if (validEditorImages.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    validEditorImages.forEachIndexed { idx, imgPath ->
                        val bmp: ImageBitmap? = remember(imgPath) {
                            BitmapFactory.decodeFile(imgPath)?.asImageBitmap()
                        }
                        if (bmp != null) {
                            Box(
                                modifier = Modifier
                                    .size(width = 148.dp, height = 148.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { fullscreenGallery = validEditorImages to idx }
                            ) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = "Картинка ${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                                IconButton(
                                    onClick = {
                                        File(imgPath).delete()
                                        editorImagePaths = editorImagePaths.filterNot { it == imgPath }
                                    },
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .size(32.dp)
                                        .padding(4.dp)
                                        .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(50))
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = "Убрать картинку", tint = Color.White, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            if (editorReminderAt != null) {
                Row(
                    modifier = Modifier.padding(bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AssistChip(
                        onClick = { pickDateTimeForReminder() },
                        leadingIcon = {
                            Icon(Icons.Default.Alarm, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = {
                            Text(
                                "Напомнить: " + SimpleDateFormat("d MMM yyyy, HH:mm", Locale("ru"))
                                    .format(Date(editorReminderAt!!))
                            )
                        },
                        trailingIcon = {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Убрать напоминание",
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { editorReminderAt = null }
                            )
                        }
                    )
                }
            }

            BasicTextField(
                value = editorValue,
                onValueChange = { editorValue = it },
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 10.dp)
                    .focusRequester(focusRequester),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = primaryTextColor),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = HashtagTransformation(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box {
                        if (editorValue.text.isEmpty() && validEditorImages.isEmpty() && editorAudioPath == null) {
                            Text(
                                "Начните писать…\n\nДобавьте #тег, несколько картинок, голос или напоминание.",
                                color = secondaryTextColor,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                        inner()
                    }
                }
            )

            // Быстрые вставки чекбоксов, дат, списков и шаблонов удалены.

            if (suggestions.isNotEmpty() && activePrefix != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    suggestions.forEach { suggestedTag ->
                        SuggestionChip(
                            onClick = {
                                val startIdx = cursor - activePrefix.length
                                val insertion = "$suggestedTag "
                                val newText = editorValue.text.replaceRange(startIdx, cursor, insertion)
                                val newCursor = startIdx + insertion.length
                                editorValue = TextFieldValue(newText, TextRange(newCursor))
                            },
                            label = { Text(suggestedTag, color = MaterialTheme.colorScheme.primary) }
                        )
                    }
                }
            } else {
                val liveTags = Regex("""#[\p{L}\p{N}_-]+""").findAll(editorValue.text)
                    .map { it.value.lowercase() }.distinct().toList()
                if (liveTags.isNotEmpty()) {
                    Text(
                        liveTags.joinToString("   "),
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                }
            }
        }
        return
    }

    val shown = notes.filter { note ->
        val noteTags = note.tags()
        val tagMatches = when {
            untaggedOnly -> noteTags.isEmpty()
            selectedTags.isEmpty() -> true
            matchAllTags -> selectedTags.all { it in noteTags }
            else -> selectedTags.any { it in noteTags }
        }
        val searchMatches = search.isBlank() ||
            note.text.contains(search, true) ||
            noteTags.any { t -> t.contains(search, true) }
        tagMatches && searchMatches
    }

    if (showTags) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            topBar = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        showTags = false
                        openedFromTagsList = false
                    }) { Text("← Назад", color = primaryTextColor) }
                    Text(
                        "Все теги",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(
                        onClick = {
                            newTagInput = ""
                            showAddTagDialog = true
                        },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("Добавить", color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false) }
                    TextButton(
                        onClick = { manageTags = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) { Text("Изменить", color = MaterialTheme.colorScheme.primary, maxLines = 1, softWrap = false) }
                }
            }
        ) { tagPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(tagPadding)
                    .padding(horizontal = 16.dp)
            ) {
                OutlinedTextField(
                    value = tagSearch,
                    onValueChange = { tagSearch = it },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 8.dp),
                    placeholder = { Text("Найти тег…") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (tagSearch.isNotEmpty()) {
                        { IconButton(onClick = { tagSearch = "" }) { Icon(Icons.Default.Close, contentDescription = "Очистить") } }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp)
                )
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Сортировка", style = MaterialTheme.typography.labelLarge, color = secondaryTextColor)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { sortTagsByCount = !sortTagsByCount }) {
                        Text(if (sortTagsByCount) "По количеству ↓" else "По алфавиту")
                    }
                }
                // Быстрые режимы фильтрации: «Без тегов» и переключатель «И / ИЛИ»
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = untaggedOnly,
                        onClick = {
                            untaggedOnly = !untaggedOnly
                            if (untaggedOnly) selectedTags = emptyList()
                        },
                        label = { Text("Без тегов (${notes.count { it.tags().isEmpty() }})") }
                    )
                    if (selectedTags.size >= 2) {
                        FilterChip(
                            selected = matchAllTags,
                            onClick = { matchAllTags = !matchAllTags },
                            label = { Text(if (matchAllTags) "Режим: И" else "Режим: ИЛИ") }
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (hasActiveFilter()) {
                        TextButton(onClick = {
                            clearAllFilters()
                            showTags = false
                        }) {
                            Text("Показать ленту (${shown.size})")
                        }
                    }
                }

                if (allKnownTags.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Default.LocalOffer, contentDescription = null, tint = secondaryTextColor)
                        Spacer(Modifier.height(12.dp))
                        Text("Пока нет тегов", style = MaterialTheme.typography.titleMedium, color = primaryTextColor)
                        Text("Добавьте #тег в любую заметку — он появится здесь.", color = secondaryTextColor)
                    }
                } else {
                    val visibleTags = allKnownTags
                        .filter { it.contains(tagSearch.trim(), ignoreCase = true) }
                        .let { list ->
                            if (sortTagsByCount) {
                                list.sortedWith(
                                    compareByDescending<String> { t -> notes.count { t in it.tags() } }
                                        .thenBy { it }
                                )
                            } else list.sorted()
                        }
                    if (visibleTags.isEmpty()) {
                        Text(
                            "По этому запросу тегов нет",
                            color = secondaryTextColor,
                            modifier = Modifier.fillMaxWidth().padding(24.dp)
                        )
                    } else LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        items(visibleTags, key = { it }) { tag ->
                            val count = notes.count { tag in it.tags() }
                            val isSelected = tag in selectedTags
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 5.dp)
                                    .clickable {
                                        toggleTagFilter(tag, fromTagsScreen = true)
                                    },
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(
                                    1.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                )
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = { toggleTagFilter(tag, fromTagsScreen = true) }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(tag, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                        Text("$count ${if (count == 1) "заметка" else if (count in 2..4) "заметки" else "заметок"}", style = MaterialTheme.typography.bodySmall, color = secondaryTextColor)
                                    }
                                    TextButton(onClick = {
                                        untaggedOnly = false
                                        selectedTags = listOf(tag)
                                        search = ""
                                        openedFromTagsList = true
                                        showTags = false
                                    }) {
                                        Text("Открыть")
                                        Icon(Icons.Default.ArrowForwardIos, contentDescription = null, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Главный экран ленты
    Scaffold(
        containerColor = Color.Transparent,
        modifier = Modifier
            .statusBarsPadding()
            .navigationBarsPadding()
            .drawWithContent {
                drawContent()
                if (holidayMode) {
                    val w = size.width
                    val h = size.height
                    for (i in 0 until 58) {
                        val x = ((i * 73f) % w)
                        val speed = 0.55f + (i % 5) * 0.13f
                        val y = ((snowPhase * h * speed + i * 47f) % h)
                        val radius = 1.2f + (i % 4) * 0.65f
                        drawCircle(Color.White.copy(alpha = 0.48f + (i % 3) * 0.12f), radius, Offset(x, y))
                    }
                }
            },
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Note(-1, "", System.currentTimeMillis(), false, null, emptyList(), null)
                val initial = if (selectedTags.isNotEmpty()) selectedTags.joinToString(" ") + " " else ""
                editorValue = TextFieldValue(initial, TextRange(initial.length))
                editorId = null
                editorPinned = false
                editorReminderAt = null
                editorImagePaths = emptyList()
                editorAudioPath = null
                savedStatus = "Черновик"
            }) { Icon(Icons.Default.Add, contentDescription = "Новая заметка") }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.ic_tagnote_header),
                        contentDescription = "TagNote",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .pointerInput(Unit) {
                                detectTapGestures(onTap = {
                                    val now = System.currentTimeMillis()
                                    logoTapCount = if (now - lastLogoTapAt <= 700L) logoTapCount + 1 else 1
                                    lastLogoTapAt = now
                                    if (logoTapCount >= 3) {
                                        holidayMode = !holidayMode
                                        logoTapCount = 0
                                        Toast.makeText(context, if (holidayMode) "Праздничный режим включён ❄" else "Праздничный режим выключен", Toast.LENGTH_SHORT).show()
                                    }
                                })
                            }
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "tagnote.",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = primaryTextColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                TextButton(onClick = { showTags = true }) {
                    Icon(Icons.Default.LocalOffer, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text("Теги")
                }
                TextButton(onClick = toggleTheme) { Text(if (dark) "☀" else "☾") }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Меню",
                            tint = primaryTextColor
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Настройки") },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            onClick = { menuOpen = false; showSettings = true }
                        )
                        DropdownMenuItem(
                            text = {
                                val badge = if (trashedNotes.isNotEmpty()) " (${trashedNotes.size})" else ""
                                Text("Корзина$badge")
                            },
                            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                            onClick = { menuOpen = false; showTrash = true }
                        )
                        DropdownMenuItem(text = { Text("Управление тегами") }, onClick = { menuOpen = false; manageTags = true })

                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Поиск заметок и тегов", color = secondaryTextColor) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = secondaryTextColor) },
                trailingIcon = if (search.isNotEmpty()) {
                    { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, contentDescription = "Очистить", tint = primaryTextColor) } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )

            // Панель быстрого фильтра в 1 тап: «Без тегов», выбор нескольких меток и режим И / ИЛИ
            val untaggedCount = remember(notes) { notes.count { it.tags().isEmpty() } }
            if ((mainFilterEnabled && (allKnownTags.isNotEmpty() || untaggedCount > 0)) || hasActiveFilter()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (selectedTags.size >= 2 && !untaggedOnly) {
                        FilterChip(
                            selected = matchAllTags,
                            onClick = { matchAllTags = !matchAllTags },
                            label = { Text(if (matchAllTags) "Режим: И" else "Режим: ИЛИ") }
                        )
                    }
                    if (untaggedCount > 0 || untaggedOnly) {
                        FilterChip(
                            selected = untaggedOnly,
                            onClick = {
                                untaggedOnly = !untaggedOnly
                                if (untaggedOnly) selectedTags = emptyList()
                            },
                            label = { Text("Без тегов ($untaggedCount)") }
                        )
                    }
                    allKnownTags.forEach { t ->
                        val active = t in selectedTags
                        FilterChip(
                            selected = active,
                            onClick = { toggleTagFilter(t, fromTagsScreen = false) },
                            label = { Text(t) }
                        )
                    }
                    if (hasActiveFilter()) {
                        TextButton(onClick = { clearAllFilters() }) {
                            Text("Сброс")
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            if (shown.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 54.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = if (notes.isEmpty()) "Пока здесь пусто" else "Ничего не найдено",
                        style = MaterialTheme.typography.titleMedium,
                        color = primaryTextColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Нажмите +, чтобы создать заметку",
                        color = secondaryTextColor
                    )
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(top = 2.dp, bottom = 144.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    items(shown, key = { it.id }) { note ->
                        SwipeableNoteCard(
                            note = note,
                            dark = dark,
                            holidayMode = holidayMode,
                            primaryTextColor = primaryTextColor,
                            secondaryTextColor = secondaryTextColor,
                            playingAudioPath = playingAudioPath,
                            isPausedAudio = isPausedAudio,
                            audioPositionMs = audioPositionMs,
                            audioDurationMs = audioDurationMs,
                            onTogglePlayAudio = { togglePlayAudio(it) },
                            onSeekAudio = { seekAudio(it) },
                            onOpenImageGallery = { paths, idx -> fullscreenGallery = paths to idx },
                            onToggleCheckbox = { targetNote, lineIdx, checked ->
                                val mutableLines = targetNote.text.lines().toMutableList()
                                if (lineIdx in mutableLines.indices) {
                                    val prefix = if (checked) "☑ " else "☐ "
                                    val rawLine = mutableLines[lineIdx]
                                    val cleanTitle = when {
                                        rawLine.startsWith("☐ ") -> rawLine.removePrefix("☐ ")
                                        rawLine.startsWith("☑ ") -> rawLine.removePrefix("☑ ")
                                        else -> rawLine
                                    }
                                    mutableLines[lineIdx] = if (checked) "☐ $cleanTitle" else "☑ $cleanTitle"
                                    db.save(
                                        id = targetNote.id,
                                        text = mutableLines.joinToString("\n"),
                                        pinned = targetNote.pinned,
                                        reminderAt = targetNote.reminderAt,
                                        imagePaths = targetNote.imagePaths,
                                        audioPath = targetNote.audioPath
                                    )
                                    refresh(triggerBackup = true)
                                }
                            },
                            onSelectTag = { clickedTag ->
                                toggleTagFilter(clickedTag, fromTagsScreen = false)
                            },
                            onOpen = {
                                editing = note
                                editorValue = TextFieldValue(note.text, TextRange(note.text.length))
                                editorId = note.id
                                editorPinned = note.pinned
                                editorReminderAt = note.reminderAt
                                editorImagePaths = note.imagePaths
                                editorAudioPath = note.audioPath
                                savedStatus = "Сохранено"
                            },
                            onTogglePin = {
                                db.setPinned(note.id, !note.pinned)
                                refresh(triggerBackup = true)
                            },
                            onRequestDelete = {
                                notePendingDelete = note
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ClickableHashtagText(
    text: String,
    style: TextStyle,
    color: Color,
    tagColor: Color,
    onTagClick: (String) -> Unit,
    onTextClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val annotated = remember(text, color, tagColor) {
        buildAnnotatedString {
            val regex = Regex("""#[\p{L}\p{N}_-]+""")
            var lastIndex = 0
            regex.findAll(text).forEach { match ->
                if (match.range.first > lastIndex) {
                    withStyle(SpanStyle(color = color)) {
                        append(text.substring(lastIndex, match.range.first))
                    }
                }
                val rawTag = match.value.lowercase()
                pushStringAnnotation(tag = "hashtag", annotation = rawTag)
                withStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold)) {
                    append(match.value)
                }
                pop()
                lastIndex = match.range.last + 1
            }
            if (lastIndex < text.length) {
                withStyle(SpanStyle(color = color)) {
                    append(text.substring(lastIndex))
                }
            }
        }
    }

    var layoutResult by remember { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = annotated,
        style = style,
        onTextLayout = { layoutResult = it },
        modifier = modifier.pointerInput(annotated) {
            detectTapGestures { offset ->
                val layout = layoutResult
                if (layout != null) {
                    val pos = layout.getOffsetForPosition(offset)
                    val tagAnn = annotated.getStringAnnotations("hashtag", pos, pos).firstOrNull()
                    if (tagAnn != null) {
                        onTagClick(tagAnn.item)
                        return@detectTapGestures
                    }
                }
                onTextClick()
            }
        }
    )
}

@Composable
private fun SwipeableNoteCard(
    note: Note,
    dark: Boolean,
    holidayMode: Boolean = false,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    playingAudioPath: String?,
    isPausedAudio: Boolean,
    audioPositionMs: Int,
    audioDurationMs: Int,
    onTogglePlayAudio: (String) -> Unit,
    onSeekAudio: (Int) -> Unit,
    onOpenImageGallery: (List<String>, Int) -> Unit,
    onToggleCheckbox: (Note, Int, Boolean) -> Unit,
    onSelectTag: (String) -> Unit,
    onOpen: () -> Unit,
    onTogglePin: () -> Unit,
    onRequestDelete: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val maxSlidePx = with(density) { 96.dp.toPx() }
    val triggerPx = with(density) { 64.dp.toPx() }
    val offsetX = remember(note.id) { Animatable(0f) }
    val cardShape = RoundedCornerShape(18.dp)

    val isSwiping = offsetX.value > 0.5f
    val solidCardColor = if (dark) Color(0xFF171A21) else Color(0xFFFFFFFF)
    val cardContainerColor = if (isSwiping) {
        solidCardColor
    } else {
        MaterialTheme.colorScheme.surface
    }

    val validImages = remember(note.imagePaths) {
        note.imagePaths.filter { File(it).exists() }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(cardShape)
            .then(
                if (isSwiping) Modifier.background(MaterialTheme.colorScheme.errorContainer)
                else Modifier
            )
    ) {
        if (isSwiping) {
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Default.Delete,
                    contentDescription = "Удалить",
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Удалить",
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .offset { IntOffset(offsetX.value.roundToInt(), 0) }
                .pointerInput(note.id) {
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            val shouldPrompt = offsetX.value >= triggerPx
                            scope.launch {
                                offsetX.animateTo(0f, animationSpec = tween(durationMillis = 180))
                            }
                            if (shouldPrompt) {
                                onRequestDelete()
                            }
                        },
                        onDragCancel = {
                            scope.launch {
                                offsetX.animateTo(0f, animationSpec = tween(durationMillis = 180))
                            }
                        },
                        onHorizontalDrag = { change, dragAmount ->
                            change.consume()
                            val next = (offsetX.value + dragAmount).coerceIn(0f, maxSlidePx)
                            scope.launch {
                                offsetX.snapTo(next)
                            }
                        }
                    )
                }
                .clickable { onOpen() }
                .drawWithContent {
                    drawContent()
                    if (holidayMode) {
                        val bulbColors = listOf(Color(0xFFFF5B6E), Color(0xFFFFD166), Color(0xFF63E6BE), Color(0xFF74C0FC), Color(0xFFD0A2FF))
                        val y = 4.dp.toPx()
                        val left = 18.dp.toPx()
                        val right = size.width - 18.dp.toPx()
                        drawLine(Color(0xFF8A9B70).copy(alpha = 0.85f), Offset(left, y), Offset(right, y), strokeWidth = 1.5.dp.toPx())
                        for (i in 0 until 9) {
                            val x = left + (right - left) * i / 8f
                            val color = bulbColors[i % bulbColors.size]
                            drawCircle(color.copy(alpha = 0.22f), radius = 8.dp.toPx(), center = Offset(x, y + 3.dp.toPx()))
                            drawCircle(color, radius = 3.dp.toPx(), center = Offset(x, y + 3.dp.toPx()))
                        }
                    }
                },
            shape = cardShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = CardDefaults.cardColors(containerColor = cardContainerColor)
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 15.dp, end = 10.dp, top = 11.dp, bottom = 11.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ClickableHashtagText(
                        text = note.text.ifBlank { "Медиа-заметка" },
                        style = MaterialTheme.typography.bodyLarge,
                        color = primaryTextColor,
                        tagColor = MaterialTheme.colorScheme.primary,
                        onTagClick = onSelectTag,
                        onTextClick = onOpen,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            if (note.pinned) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (note.pinned) "Открепить" else "Закрепить",
                            tint = if (note.pinned) MaterialTheme.colorScheme.primary else secondaryTextColor
                        )
                    }
                }

                // Интерактивные пункты чекбокса ("☐ " / "☑ ") прямо в карточке заметки
                val checkLines = remember(note.text) {
                    note.text.lines().mapIndexedNotNull { lineIdx, line ->
                        when {
                            line.startsWith("☐ ") -> Triple(lineIdx, false, line.removePrefix("☐ "))
                            line.startsWith("☑ ") -> Triple(lineIdx, true, line.removePrefix("☑ "))
                            else -> null
                        }
                    }
                }
                if (checkLines.isNotEmpty()) {
                    Spacer(Modifier.height(6.dp))
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        checkLines.forEach { (lineIdx, checked, itemTitle) ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        onToggleCheckbox(note, lineIdx, checked)
                                    }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (checked) "☑" else "☐",
                                    color = if (checked) MaterialTheme.colorScheme.primary else secondaryTextColor,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = itemTitle,
                                    color = if (checked) secondaryTextColor else primaryTextColor,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }

                // Кликабельные плашки тегов карточки
                val noteTags = note.tags()
                if (noteTags.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        noteTags.forEach { t ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f),
                                modifier = Modifier.clickable { onSelectTag(t) }
                            ) {
                                Text(
                                    text = t,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                }

                val missingImagesCount = note.imagePaths.size - validImages.size
                val missingAudio = note.audioPath != null && !File(note.audioPath).exists()
                if (missingImagesCount > 0 || missingAudio) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = buildString {
                            append("⚠ Медиафайл не найден на устройстве")
                            if (missingImagesCount > 0) append(" (фото: $missingImagesCount)")
                            if (missingAudio) append(" (аудио)")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                // Несколько картинок в карточке заметки
                if (validImages.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    if (validImages.size == 1) {
                        val bmp: ImageBitmap? = remember(validImages[0]) {
                            BitmapFactory.decodeFile(validImages[0])?.asImageBitmap()
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(end = 8.dp)
                                    .height(150.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onOpenImageGallery(validImages, 0) }
                            )
                        }
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            validImages.forEachIndexed { idx, imgPath ->
                                val bmp: ImageBitmap? = remember(imgPath) {
                                    BitmapFactory.decodeFile(imgPath)?.asImageBitmap()
                                }
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(width = 140.dp, height = 132.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .clickable { onOpenImageGallery(validImages, idx) }
                                    )
                                }
                            }
                        }
                    }
                }

                if (note.audioPath != null && File(note.audioPath).exists()) {
                    val aud = note.audioPath
                    val isCurrent = playingAudioPath == aud
                    val isPlayingCurrent = isCurrent && !isPausedAudio
                    val totalMs = remember(aud, audioDurationMs, isCurrent) {
                        if (isCurrent && audioDurationMs > 0) audioDurationMs else probeAudioDurationMs(aud)
                    }
                    val currentPos = if (isCurrent) audioPositionMs else 0

                    Spacer(Modifier.height(8.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(end = 8.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isPlayingCurrent) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = if (isPlayingCurrent) "Пауза" else "Слушать",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clickable { onTogglePlayAudio(aud) }
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = if (isPlayingCurrent) "Играет голосовая заметка…" else "Голосовая заметка",
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryTextColor,
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onTogglePlayAudio(aud) }
                            )
                            Text(
                                text = "${formatDuration(currentPos)} / ${formatDuration(totalMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = secondaryTextColor
                            )
                        }
                        if (totalMs > 0 && isCurrent) {
                            Slider(
                                value = currentPos.toFloat().coerceIn(0f, totalMs.toFloat()),
                                onValueChange = { onSeekAudio(it.toInt()) },
                                valueRange = 0f..totalMs.coerceAtLeast(1).toFloat(),
                                modifier = Modifier.height(22.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(note.updatedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = secondaryTextColor
                    )
                    if (note.reminderAt != null) {
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = Icons.Default.Alarm,
                            contentDescription = null,
                            modifier = Modifier.size(13.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(note.reminderAt)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

fun highlightHashtags(text: String, color: Color): AnnotatedString {
    return buildAnnotatedString {
        val regex = Regex("""#[\p{L}\p{N}_-]+""")
        var lastIndex = 0
        regex.findAll(text).forEach { match ->
            if (match.range.first > lastIndex) {
                append(text.substring(lastIndex, match.range.first))
            }
            withStyle(SpanStyle(color = color, fontWeight = FontWeight.SemiBold)) {
                append(match.value)
            }
            lastIndex = match.range.last + 1
        }
        if (lastIndex < text.length) {
            append(text.substring(lastIndex))
        }
    }
}

class HashtagTransformation(private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(highlightHashtags(text.text, color), OffsetMapping.Identity)
    }
}
