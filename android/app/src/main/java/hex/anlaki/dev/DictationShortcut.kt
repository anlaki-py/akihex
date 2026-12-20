package hex.anlaki.dev

import android.app.Activity
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon

internal class DictationShortcut(private val activity: Activity) {
    private val manager = activity.getSystemService(ShortcutManager::class.java)

    fun isPinned() = manager.pinnedShortcuts.any { it.id == ID }

    fun requestPin(): Boolean {
        if (!manager.isRequestPinShortcutSupported) return false
        val shortcut = ShortcutInfo.Builder(activity, ID)
            .setShortLabel(activity.getString(R.string.dictate))
            .setIcon(Icon.createWithResource(activity, R.mipmap.ic_launcher))
            .setIntent(Intent(activity, PinnedDictationActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            })
            .build()
        return manager.requestPinShortcut(shortcut, null)
    }

    private companion object {
        const val ID = "dictate"
    }
}
