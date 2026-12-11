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
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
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
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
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
    val reminderAt: Long? = null
) {
    fun tags(): List<String> = Regex("""#[\p{L}\p{N}_-]+""").findAll(text)
        .map { it.value.lowercase() }.distinct().toList()
}

class NotesDb(context: Context) :
    SQLiteOpenHelper(context, "tagnote.db", null, 3) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, updated_at INTEGER NOT NULL, pinned INTEGER NOT NULL DEFAULT 0, reminder_at INTEGER)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE notes ADD COLUMN reminder_at INTEGER")
        }
    }

    fun all(): List<Note> {
        val out = mutableListOf<Note>()
        readableDatabase.rawQuery(
            "SELECT id,text,updated_at,pinned,reminder_at FROM notes ORDER BY pinned DESC, updated_at DESC", null
        ).use { c ->
            while (c.moveToNext()) {
                val rem = if (c.isNull(4)) null else c.getLong(4)
                out.add(Note(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) == 1, rem))
            }
        }
        return out
    }

    fun save(id: Long?, text: String, pinned: Boolean = false, reminderAt: Long? = null): Long {
        val values = ContentValues().apply {
            put("text", text.trim())
            put("updated_at", System.currentTimeMillis())
            put("pinned", if (pinned) 1 else 0)
            if (reminderAt != null) put("reminder_at", reminderAt) else putNull("reminder_at")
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

    fun delete(id: Long) {
        writableDatabase.delete("notes", "id=?", arrayOf(id.toString()))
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

    fun exportJson(): String {
        val array = JSONArray()
        all().forEach { n ->
            val obj = JSONObject()
                .put("text", n.text)
                .put("updatedAt", n.updatedAt)
                .put("pinned", n.pinned)
            if (n.reminderAt != null) obj.put("reminderAt", n.reminderAt)
            array.put(obj)
        }
        return JSONObject().put("format", "TagNoteBackup").put("version", 3).put("notes", array).toString(2)
    }

    fun importJson(json: String): Int {
        val root = JSONObject(json)
        require(root.optString("format") == "TagNoteBackup") { "Это не резервная копия TagNote" }
        val array = root.getJSONArray("notes")
        var count = 0
        writableDatabase.beginTransaction()
        try {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val text = item.optString("text").trim()
                if (text.isNotEmpty()) {
                    val rem = if (item.has("reminderAt") && !item.isNull("reminderAt")) item.optLong("reminderAt") else null
                    val values = ContentValues().apply {
                        put("text", text)
                        put("updated_at", item.optLong("updatedAt", System.currentTimeMillis()))
                        put("pinned", if (item.optBoolean("pinned")) 1 else 0)
                        if (rem != null) put("reminder_at", rem) else putNull("reminder_at")
                    }
                    writableDatabase.insert("notes", null, values)
                    count++
                }
            }
            writableDatabase.setTransactionSuccessful()
        } finally {
            writableDatabase.endTransaction()
        }
        return count
    }
}

class AppPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("tagnote_prefs", Context.MODE_PRIVATE)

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

class MainActivity : ComponentActivity() {
    private lateinit var db: NotesDb
    private lateinit var prefs: AppPrefs
    private var exportText = ""
    private var onImportedCallback: (() -> Unit)? = null
    private var onWallpaperChangedCallback: (() -> Unit)? = null
    private var onAutoBackupUriSelectedCallback: ((Uri) -> Unit)? = null

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) {
            contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportText) }
            Toast.makeText(this, "Резервная копия сохранена", Toast.LENGTH_SHORT).show()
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
            val count = db.importJson(json)
            onImportedCallback?.invoke()
            Toast.makeText(this, "Импортировано заметок: $count", Toast.LENGTH_LONG).show()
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

    private val notifPermissionLauncher = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = NotesDb(this)
        prefs = AppPrefs(this)
        ReminderReceiver.ensureChannel(this)

        setContent {
            var dark by remember { mutableStateOf(prefs.darkTheme) }
            var refreshKey by remember { mutableIntStateOf(0) }
            var wallpaperVersion by remember { mutableIntStateOf(0) }
            var autoBackupEnabled by remember { mutableStateOf(prefs.autoBackupEnabled) }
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
                    onSurfaceVariant = Color(0xFFC7CDD6),
                    outlineVariant = Color(0xFF343B48)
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
                        onExport = {
                            exportText = db.exportJson()
                            exportLauncher.launch("TagNote-backup-${System.currentTimeMillis()}.json")
                        },
                        onImport = { importLauncher.launch(arrayOf("application/json", "text/*")) },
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
    dark: Boolean,
    hasWallpaper: Boolean,
    wallpaperDim: Float,
    onWallpaperDimChange: (Float) -> Unit,
    onPickWallpaper: () -> Unit,
    onClearWallpaper: () -> Unit,
    autoBackupEnabled: Boolean,
    autoBackupFileName: String,
    onToggleAutoBackup: (Boolean) -> Unit,
    onChooseAutoBackupFile: () -> Unit,
    onDataChanged: () -> Unit,
    onRequestNotificationPermission: () -> Unit,
    toggleTheme: () -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
    refreshKey: Int
) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(db.all()) }
    var search by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var openedFromTagsList by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Note?>(null) }
    var editorValue by remember { mutableStateOf(TextFieldValue("")) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var editorPinned by remember { mutableStateOf(false) }
    var editorReminderAt by remember { mutableStateOf<Long?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    var manageTags by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var tagToEdit by remember { mutableStateOf<String?>(null) }
    var tagName by remember { mutableStateOf("") }
    var savedStatus by remember { mutableStateOf("На устройстве") }
    var notePendingDelete by remember { mutableStateOf<Note?>(null) }

    fun refresh(triggerBackup: Boolean = false) {
        notes = db.all()
        if (triggerBackup) onDataChanged()
    }

    LaunchedEffect(refreshKey) { refresh(false) }

    // Автосохранение текста, закрепления и напоминания
    LaunchedEffect(editing, editorValue.text, editorPinned, editorReminderAt) {
        if (editing != null && editorValue.text.isNotBlank()) {
            savedStatus = "Сохранение…"
            delay(650)
            val savedId = db.save(editorId, editorValue.text, editorPinned, editorReminderAt)
            editorId = savedId
            if (editorReminderAt != null && editorReminderAt!! > System.currentTimeMillis()) {
                ReminderReceiver.scheduleReminder(context, savedId, editorValue.text.trim(), editorReminderAt!!)
            } else {
                ReminderReceiver.cancelReminder(context, savedId)
            }
            refresh(triggerBackup = true)
            savedStatus = "Сохранено"
        }
    }

    fun closeEditor() {
        if (editorValue.text.isNotBlank()) {
            val savedId = db.save(editorId, editorValue.text, editorPinned, editorReminderAt)
            editorId = savedId
            if (editorReminderAt != null && editorReminderAt!! > System.currentTimeMillis()) {
                ReminderReceiver.scheduleReminder(context, savedId, editorValue.text.trim(), editorReminderAt!!)
            } else {
                ReminderReceiver.cancelReminder(context, savedId)
            }
            refresh(triggerBackup = true)
        } else if (editorId != null) {
            ReminderReceiver.cancelReminder(context, editorId!!)
            db.delete(editorId!!)
            refresh(triggerBackup = true)
        }
        editing = null
        editorId = null
        editorPinned = false
        editorReminderAt = null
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

    // Диалог подтверждения удаления при свайпе слева направо
    if (notePendingDelete != null) {
        val target = notePendingDelete!!
        AlertDialog(
            onDismissRequest = { notePendingDelete = null },
            title = { Text("удалить заметку?") },
            text = {
                Text(
                    text = target.text,
                    maxLines = 4,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    ReminderReceiver.cancelReminder(context, target.id)
                    db.delete(target.id)
                    if (editorId == target.id) {
                        editing = null
                        editorId = null
                        editorPinned = false
                        editorReminderAt = null
                    }
                    notePendingDelete = null
                    refresh(triggerBackup = true)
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
                    val clean = tagName.trim().removePrefix("#")
                    db.replaceTag(tagToEdit!!, clean.takeIf { it.isNotBlank() }?.let { "#$it" })
                    tagToEdit = null
                    refresh(triggerBackup = true)
                    if (selectedTag != null) selectedTag = null
                }) { Text("Сохранить") }
            },
            dismissButton = { TextButton(onClick = { tagToEdit = null }) { Text("Отмена") } }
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

    val allKnownTags = remember(notes) { notes.flatMap { it.tags() }.distinct().sorted() }

    // Пошаговый свайп назад:
    // 1) Из отфильтрованного по тегу списка -> возврат в экран «Все теги» (если заходили оттуда), затем на главную
    BackHandler(enabled = editing == null && !showSettings && !showTags && selectedTag != null) {
        selectedTag = null
        if (openedFromTagsList) {
            showTags = true
            openedFromTagsList = false
        }
    }

    // 2) Из экрана «Все теги» -> на главную
    BackHandler(enabled = editing == null && !showSettings && showTags) {
        showTags = false
        openedFromTagsList = false
    }

    // 3) Из экрана «Настройки» -> назад
    BackHandler(enabled = editing == null && showSettings) {
        showSettings = false
    }

    // Экран настроек
    if (showSettings) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            topBar = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showSettings = false }) { Text("← Назад") }
                    Text("Настройки", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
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
                // Пункт 3: Смена фона приложения на свою картинку с памяти смартфона
                Card(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Image, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Фон приложения (своя картинка)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    if (hasWallpaper) "Установлено изображение из памяти устройства" else "Используется стандартный однотонный фон",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onPickWallpaper) {
                                Text(if (hasWallpaper) "Изменить картинку" else "Выбрать из памяти")
                            }
                            if (hasWallpaper) {
                                OutlinedButton(onClick = onClearWallpaper) {
                                    Text("Сбросить")
                                }
                            }
                        }
                        if (hasWallpaper) {
                            Text(
                                "Затемнение фона для читаемости текста: ${(wallpaperDim * 100).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Slider(
                                value = wallpaperDim,
                                onValueChange = onWallpaperDimChange,
                                valueRange = 0.15f..0.85f
                            )
                        }
                    }
                }

                // Пункт 4: Автоматическая резервная копия в память смартфона с перезаписью
                Card(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Автоматическая резервная копия", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "При каждом изменении заметок перезаписывать единый JSON-файл в памяти смартфона.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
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
                                Text("Выбрать другой файл для перезаписи")
                            }
                        }
                    }
                }

                // Тема и ручной экспорт/импорт
                Card(
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                ) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Тёмная тема оформления", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                            Switch(checked = dark, onCheckedChange = { toggleTheme() })
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = onExport, modifier = Modifier.weight(1f)) {
                                Text("Экспорт JSON")
                            }
                            OutlinedButton(onClick = onImport, modifier = Modifier.weight(1f)) {
                                Text("Импорт JSON")
                            }
                        }
                    }
                }
            }
        }
        return
    }

    // Экран редактора заметки (с выбором даты и времени напоминания)
    if (editing != null) {
        BackHandler { closeEditor() }
        val focusRequester = remember { FocusRequester() }
        LaunchedEffect(Unit) {
            if (editorValue.text.isEmpty()) focusRequester.requestFocus()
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
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { closeEditor() }) { Text("Готово") }
                Spacer(Modifier.weight(1f))
                Text(
                    savedStatus,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                IconButton(onClick = { pickDateTimeForReminder() }) {
                    Icon(
                        imageVector = Icons.Default.Alarm,
                        contentDescription = "Напоминание",
                        tint = if (editorReminderAt != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = {
                    editorPinned = !editorPinned
                    if (editorId != null) {
                        db.setPinned(editorId!!, editorPinned)
                        refresh(triggerBackup = true)
                    }
                }) {
                    Icon(
                        if (editorPinned) Icons.Default.Star else Icons.Default.StarBorder,
                        contentDescription = "Закрепить заметку",
                        tint = if (editorPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (editorId != null) {
                    TextButton(onClick = {
                        ReminderReceiver.cancelReminder(context, editorId!!)
                        db.delete(editorId!!)
                        refresh(triggerBackup = true)
                        editing = null
                        editorId = null
                        editorPinned = false
                        editorReminderAt = null
                        savedStatus = "На устройстве"
                    }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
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
                    .focusRequester(focusRequester),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = HashtagTransformation(MaterialTheme.colorScheme.primary),
                decorationBox = { inner ->
                    Box {
                        if (editorValue.text.isEmpty()) Text(
                            "Начните писать…\n\nДобавьте #тег в любом месте текста или нажмите на будильник сверху для напоминания.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyLarge
                        )
                        inner()
                    }
                }
            )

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

    val shown = notes.filter {
        (selectedTag == null || selectedTag in it.tags()) &&
        (search.isBlank() || it.text.contains(search, true) || it.tags().any { t -> t.contains(search, true) })
    }

    // Экран списка всех тегов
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
                    }) { Text("← Назад") }
                    Text("Все теги", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { manageTags = true }) { Text("Изменить") }
                }
            }
        ) { tagPadding ->
            if (allKnownTags.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(tagPadding).padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(Icons.Default.LocalOffer, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    Text("Пока нет тегов", style = MaterialTheme.typography.titleMedium)
                    Text("Добавьте #тег в любую заметку — он появится здесь.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(tagPadding).padding(horizontal = 16.dp),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(allKnownTags, key = { it }) { tag ->
                        val count = notes.count { tag in it.tags() }
                        Card(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp).clickable {
                                selectedTag = tag
                                search = ""
                                openedFromTagsList = true
                                showTags = false
                            },
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.LocalOffer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(tag, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                                    Text("$count ${if (count == 1) "заметка" else if (count in 2..4) "заметки" else "заметок"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ArrowForwardIos, contentDescription = "Открыть заметки", tint = MaterialTheme.colorScheme.onSurfaceVariant)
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
        modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Note(-1, "", System.currentTimeMillis(), false, null)
                val initial = if (selectedTag != null) "$selectedTag " else ""
                editorValue = TextFieldValue(initial, TextRange(initial.length))
                editorId = null
                editorPinned = false
                editorReminderAt = null
                savedStatus = "Черновик"
            }) { Icon(Icons.Default.Add, contentDescription = "Новая заметка") }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("tagnote.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                    Text(
                        "Мысли. Теги. Ничего лишнего.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = { showTags = true }) {
                    Icon(Icons.Default.LocalOffer, contentDescription = null)
                    Spacer(Modifier.width(5.dp))
                    Text("Теги")
                }
                TextButton(onClick = toggleTheme) { Text(if (dark) "☀" else "☾") }
                Box {
                    IconButton(onClick = { menuOpen = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Меню") }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Настройки") },
                            leadingIcon = { Icon(Icons.Default.Settings, contentDescription = null) },
                            onClick = { menuOpen = false; showSettings = true }
                        )
                        DropdownMenuItem(text = { Text("Управление тегами") }, onClick = { menuOpen = false; manageTags = true })
                        DropdownMenuItem(text = { Text("Экспортировать копию") }, onClick = { menuOpen = false; onExport() })
                        DropdownMenuItem(text = { Text("Импортировать копию") }, onClick = { menuOpen = false; onImport() })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Поиск заметок и тегов") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = if (search.isNotEmpty()) {
                    { IconButton(onClick = { search = "" }) { Icon(Icons.Default.Close, contentDescription = "Очистить") } }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(16.dp)
            )
            if (selectedTag != null) {
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AssistChip(
                        onClick = {
                            selectedTag = null
                            openedFromTagsList = false
                        },
                        label = { Text("Фильтр: $selectedTag") },
                        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Сбросить фильтр", modifier = Modifier.size(16.dp)) }
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = {
                        selectedTag = null
                        openedFromTagsList = false
                        showTags = true
                    }) { Text("Все теги") }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (shown.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 54.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        if (notes.isEmpty()) "Пока здесь пусто" else "Ничего не найдено",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        "Нажмите +, чтобы создать заметку",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(contentPadding = PaddingValues(bottom = 84.dp)) {
                    items(shown, key = { it.id }) { note ->
                        SwipeableNoteCard(
                            note = note,
                            dark = dark,
                            onOpen = {
                                editing = note
                                editorValue = TextFieldValue(note.text, TextRange(note.text.length))
                                editorId = note.id
                                editorPinned = note.pinned
                                editorReminderAt = note.reminderAt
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
private fun SwipeableNoteCard(
    note: Note,
    dark: Boolean,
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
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
                .clickable { onOpen() },
            shape = cardShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            colors = CardDefaults.cardColors(containerColor = cardContainerColor)
        ) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = highlightHashtags(note.text, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    IconButton(onClick = onTogglePin) {
                        Icon(
                            if (note.pinned) Icons.Default.Star else Icons.Default.StarBorder,
                            contentDescription = if (note.pinned) "Открепить" else "Закрепить",
                            tint = if (note.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(note.updatedAt)),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
        append(text)
        Regex("""#[\p{L}\p{N}_-]+""").findAll(text).forEach { match ->
            addStyle(
                SpanStyle(color = color, fontWeight = FontWeight.SemiBold),
                match.range.first,
                match.range.last + 1
            )
        }
    }
}

class HashtagTransformation(private val color: Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(highlightHashtags(text.text, color), OffsetMapping.Identity)
    }
}
