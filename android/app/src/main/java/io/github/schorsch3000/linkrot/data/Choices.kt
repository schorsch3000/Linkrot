package io.github.schorsch3000.linkrot.data

import android.content.Context
import androidx.core.content.edit

/** What was picked for the last upload: the next one starts with it. No secret, a plain preference. */
class Choices(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("choices", Context.MODE_PRIVATE)

    var lifetime: String?
        get() = prefs.getString(LIFETIME, null)
        set(value) = prefs.edit { putString(LIFETIME, value) }

    /** The number of downloads, 0 for unlimited, null if never picked (the default of the host). */
    var uses: Int?
        get() = if (prefs.contains(USES)) prefs.getInt(USES, 0) else null
        set(value) = prefs.edit { if (value == null) remove(USES) else putInt(USES, value) }

    private companion object {
        const val LIFETIME = "lifetime"
        const val USES = "uses"
    }
}
