# TagNote 1.18

Исправлены ошибки компиляции Kotlin в `MainActivity.kt`:
- Параметр `prefs: AppPrefs` передан явно в `TagNoteApp`, поэтому `prefs` всегда доступен внутри композабла.
- Убраны неоднозначности вывода типов (`Cannot infer type`, `Overload resolution ambiguity`) при формировании `allKnownTags` и обновлении пользовательских тегов.
