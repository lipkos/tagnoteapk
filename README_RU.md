# TagNote 1.17

Исправлена ошибка компиляции Kotlin в `MainActivity.kt`:
- Объявления `customTags`, `saveCustomTags` и `allKnownTags` перенесены выше блока `if (tagToEdit != null)`, чтобы устранить обращение к переменным до их инициализации.
