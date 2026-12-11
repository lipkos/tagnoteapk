# TagNote 1.23

Исправлена ошибка компиляции Kotlin в `MainActivity.kt`:
- Переключение чекбоксов (`☐` / `☑`) в карточке заметки вынесено в колбэк `onToggleCheckbox`, чтобы `SwipeableNoteCard` не обращался напрямую к `db` и `refresh` из внешнего скоупа.
