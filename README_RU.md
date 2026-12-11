# TagNote 1.11

Исправлена ошибка компиляции Kotlin (`:app:compileDebugKotlin`):
- Заменён значок `DeleteOutline` на надёжно поддерживаемый `Icons.Default.Delete`.
- Защищён диапазон шкалы прогресса аудио (`0f..totalMs.coerceAtLeast(1).toFloat()`).
