package dev.flipworks.game

import android.content.Context
import androidx.core.content.edit
import dev.flipworks.sim.Ledger

/** Keeps the [Ledger] between launches as its own text encoding in private preferences. */
class SaveStore(context: Context) {
    private val prefs = context.getSharedPreferences("workshop", Context.MODE_PRIVATE)

    fun load(): Ledger = prefs.getString(KEY, null)?.let { runCatching { Ledger.decode(it) }.getOrNull() } ?: Ledger()

    fun save(ledger: Ledger) {
        prefs.edit { putString(KEY, ledger.encode()) }
    }

    fun clear() {
        prefs.edit { remove(KEY) }
    }

    private companion object {
        const val KEY = "ledger"
    }
}
