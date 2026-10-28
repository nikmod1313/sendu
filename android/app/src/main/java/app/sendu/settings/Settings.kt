package app.sendu.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.TimeUnit

enum class BufferMode(val label: String, val delayMs: Long?) {
    FIVE_MIN("5 minutes", TimeUnit.MINUTES.toMillis(5)),
    TEN_MIN("10 minutes", TimeUnit.MINUTES.toMillis(10)),
    MANUAL("Only when I end the memory", null),
}

/** Small user preferences. Plain SharedPreferences: two values don't justify more machinery. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _bufferMode = MutableStateFlow(
        runCatching { BufferMode.valueOf(prefs.getString("buffer", null)!!) }.getOrDefault(BufferMode.FIVE_MIN),
    )
    val bufferMode: StateFlow<BufferMode> = _bufferMode

    private val _autoEndHours = MutableStateFlow(prefs.getInt("auto_end_hours", 4))
    val autoEndHours: StateFlow<Int> = _autoEndHours

    fun setBufferMode(m: BufferMode) {
        prefs.edit().putString("buffer", m.name).apply()
        _bufferMode.value = m
    }

    fun setAutoEndHours(h: Int) {
        prefs.edit().putInt("auto_end_hours", h).apply()
        _autoEndHours.value = h
    }

    /** When an item captured now may leave the phone. MANUAL holds it until the memory ends. */
    fun sendAfter(now: Long): Long = bufferMode.value.delayMs?.let { now + it } ?: Long.MAX_VALUE

    fun autoEndMs(): Long = TimeUnit.HOURS.toMillis(autoEndHours.value.toLong())
}
