# TagNote 1.12

Исправлена ошибка компиляции Kotlin:
- Убран вызов `rememberLauncherForActivityResult` внутри `TagNoteApp` (заменён на `registerForActivityResult` в `MainActivity` по аналогии с остальными лаунчерами).
