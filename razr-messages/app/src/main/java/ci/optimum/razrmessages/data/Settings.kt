package ci.optimum.razrmessages.data

import android.content.Context

enum class ThemeMode(val label: String) { SYSTEM("Système"), LIGHT("Clair"), DARK("Sombre") }

enum class LockPreview(val label: String) { HIDDEN("Masquer la notification"), PRIVATE("Masquer le contenu"), FULL("Contenu complet") }

/** Préférences simples. Le brouillon du nouveau message y est aussi conservé. */
class Settings(context: Context) {
    private val p = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var theme: ThemeMode
        get() = ThemeMode.valueOf(p.getString("theme", null) ?: ThemeMode.SYSTEM.name)
        set(v) = p.edit().putString("theme", v.name).apply()
    var lockPreview: LockPreview
        get() = LockPreview.valueOf(p.getString("lock", null) ?: LockPreview.PRIVATE.name)
        set(v) = p.edit().putString("lock", v.name).apply()
    var deliveryReports: Boolean
        get() = p.getBoolean("delivery", false)
        set(v) = p.edit().putBoolean("delivery", v).apply()
    var newRecipient: String
        get() = p.getString("newRecipient", "") ?: ""
        set(v) = p.edit().putString("newRecipient", v).apply()
    var newBody: String
        get() = p.getString("newBody", "") ?: ""
        set(v) = p.edit().putString("newBody", v).apply()
}
