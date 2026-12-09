package com.tagnote.app

import android.content.ContentValues
import android.net.Uri
import android.os.Bundle
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.LocalOffer
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class Note(val id: Long, val text: String, val updatedAt: Long, val pinned: Boolean) {
    fun tags(): List<String> = Regex("""#[\p{L}\p{N}_-]+""").findAll(text)
        .map { it.value.lowercase() }.distinct().toList()
}

class NotesDb(context: android.content.Context) :
    SQLiteOpenHelper(context, "tagnote.db", null, 2) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY AUTOINCREMENT, text TEXT NOT NULL, updated_at INTEGER NOT NULL, pinned INTEGER NOT NULL DEFAULT 0)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE notes ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
        }
    }

    fun all(): List<Note> {
        val out = mutableListOf<Note>()
        readableDatabase.rawQuery(
            "SELECT id,text,updated_at,pinned FROM notes ORDER BY pinned DESC, updated_at DESC", null
        ).use { c ->
            while (c.moveToNext()) out.add(Note(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) == 1))
        }
        return out
    }

    fun save(id: Long?, text: String, pinned: Boolean = false): Long {
        val values = ContentValues().apply {
            put("text", text.trim())
            put("updated_at", System.currentTimeMillis())
            put("pinned", if (pinned) 1 else 0)
        }
        if (id == null || id < 0) return writableDatabase.insert("notes", null, values)
        writableDatabase.update("notes", values, "id=?", arrayOf(id.toString()))
        return id
    }

    fun setPinned(id: Long, pinned: Boolean) {
        writableDatabase.execSQL("UPDATE notes SET pinned=? WHERE id=?", arrayOf(if (pinned) 1 else 0, id))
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
            array.put(JSONObject().put("text", n.text).put("updatedAt", n.updatedAt).put("pinned", n.pinned))
        }
        return JSONObject().put("format", "TagNoteBackup").put("version", 2).put("notes", array).toString(2)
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
                    val values = ContentValues().apply {
                        put("text", text)
                        put("updated_at", item.optLong("updatedAt", System.currentTimeMillis()))
                        put("pinned", if (item.optBoolean("pinned")) 1 else 0)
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

class MainActivity : ComponentActivity() {
    private lateinit var db: NotesDb
    private var exportText = ""
    private var onImportedCallback: (() -> Unit)? = null

    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri: Uri? ->
        if (uri != null) contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { it.write(exportText) }
    }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val json = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: return@registerForActivityResult
            val count = db.importJson(json)
            onImportedCallback?.invoke()
            android.widget.Toast.makeText(this, "Импортировано заметок: $count", android.widget.Toast.LENGTH_LONG).show()
        } catch (e: Exception) {
            android.widget.Toast.makeText(this, "Ошибка импорта: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        db = NotesDb(this)
        setContent {
            var dark by remember { mutableStateOf(true) }
            var refreshKey by remember { mutableIntStateOf(0) }
            onImportedCallback = { refreshKey++ }
            MaterialTheme(colorScheme = if (dark) darkColorScheme() else lightColorScheme()) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    TagNoteApp(
                        db = db,
                        dark = dark,
                        toggleTheme = { dark = !dark },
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
    db: NotesDb, dark: Boolean, toggleTheme: () -> Unit,
    onExport: () -> Unit, onImport: () -> Unit, refreshKey: Int
) {
    var notes by remember { mutableStateOf(db.all()) }
    var search by remember { mutableStateOf("") }
    var selectedTag by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Note?>(null) }
    var editorValue by remember { mutableStateOf(TextFieldValue("")) }
    var editorId by remember { mutableStateOf<Long?>(null) }
    var editorPinned by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var manageTags by remember { mutableStateOf(false) }
    var showTags by remember { mutableStateOf(false) }
    var tagToEdit by remember { mutableStateOf<String?>(null) }
    var tagName by remember { mutableStateOf("") }
    var savedStatus by remember { mutableStateOf("На устройстве") }
    var notePendingDelete by remember { mutableStateOf<Note?>(null) }

    fun refresh() { notes = db.all() }

    LaunchedEffect(refreshKey) { refresh() }

    LaunchedEffect(editing, editorValue.text, editorPinned) {
        if (editing != null && editorValue.text.isNotBlank()) {
            savedStatus = "Сохранение…"
            delay(650)
            editorId = db.save(editorId, editorValue.text, editorPinned)
            refresh()
            savedStatus = "Сохранено"
        }
    }

    fun closeEditor() {
        if (editorValue.text.isNotBlank()) {
            editorId = db.save(editorId, editorValue.text, editorPinned)
            refresh()
        } else if (editorId != null) {
            db.delete(editorId!!)
            refresh()
        }
        editing = null
        editorId = null
        editorPinned = false
        savedStatus = "На устройстве"
    }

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
                    db.delete(target.id)
                    if (editorId == target.id) {
                        editing = null
                        editorId = null
                        editorPinned = false
                    }
                    notePendingDelete = null
                    refresh()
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
                    refresh()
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

    BackHandler(enabled = editing == null && !showTags && selectedTag != null) {
        selectedTag = null
    }

    BackHandler(enabled = showTags) { showTags = false }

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
                IconButton(onClick = {
                    editorPinned = !editorPinned
                    if (editorId != null) {
                        db.setPinned(editorId!!, editorPinned)
                        refresh()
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
                        db.delete(editorId!!)
                        refresh()
                        editing = null
                        editorId = null
                        editorPinned = false
                        savedStatus = "На устройстве"
                    }) { Text("Удалить", color = MaterialTheme.colorScheme.error) }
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
                            "Начните писать…\n\nДобавьте #тег в любом месте текста.",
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

    if (showTags) {
        Scaffold(
            modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
            topBar = {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = { showTags = false }) { Text("← Назад") }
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

    Scaffold(
        modifier = Modifier.statusBarsPadding().navigationBarsPadding(),
        floatingActionButton = {
            FloatingActionButton(onClick = {
                editing = Note(-1, "", System.currentTimeMillis(), false)
                val initial = if (selectedTag != null) "$selectedTag " else ""
                editorValue = TextFieldValue(initial, TextRange(initial.length))
                editorId = null
                editorPinned = false
                savedStatus = "Черновик"
            }) { Icon(Icons.Default.Add, contentDescription = "Новая заметка") }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp)) {
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("tagnote.", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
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
                        onClick = { selectedTag = null },
                        label = { Text("Фильтр: $selectedTag") },
                        trailingIcon = { Icon(Icons.Default.Close, contentDescription = "Сбросить фильтр", modifier = Modifier.size(16.dp)) }
                    )
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { showTags = true }) { Text("Все теги") }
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
                            onOpen = {
                                editing = note
                                editorValue = TextFieldValue(note.text, TextRange(note.text.length))
                                editorId = note.id
                                editorPinned = note.pinned
                                savedStatus = "Сохранено"
                            },
                            onTogglePin = {
                                db.setPinned(note.id, !note.pinned)
                                refresh()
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

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clip(cardShape)
            .background(MaterialTheme.colorScheme.errorContainer)
    ) {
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
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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
                Text(
                    SimpleDateFormat("d MMM, HH:mm", Locale("ru")).format(Date(note.updatedAt)),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

fun highlightHashtags(text: String, color: androidx.compose.ui.graphics.Color): AnnotatedString {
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

class HashtagTransformation(private val color: androidx.compose.ui.graphics.Color) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        return TransformedText(highlightHashtags(text.text, color), OffsetMapping.Identity)
    }
}
