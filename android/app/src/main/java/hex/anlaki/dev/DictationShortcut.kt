package hex.anlaki.dev

import android.app.Activity
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager

internal class DictationShortcut(private val activity: Activity) {
    private val manager = activity.getSystemService(ShortcutManager::class.java)

    fun isPinned() = manager.pinnedShortcuts.any { it.id == ID }

    fun requestPin(): Boolean {
        if (!manager.isRequestPinShortcutSupported) return false
        // Pin the launcher shortcut declared in res/xml/shortcuts.xml by its existing ID.
        val shortcut = ShortcutInfo.Builder(activity, ID).build()
        return manager.requestPinShortcut(shortcut, null)
    }

    private companion object {
        const val ID = "dictate"
    }
}
