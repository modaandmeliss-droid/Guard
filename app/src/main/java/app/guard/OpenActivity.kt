package app.guard

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/**
 * Точка входу для основного профілю: наміри з нього пересилаються сюди. Коли вхід спрацював,
 * другий значок Guard у профілі більше не потрібен.
 */
class OpenActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Policy(this).hideProfileLauncher()
        startActivity(Intent(this, VaultActivity::class.java))
        finish()
    }

    companion object {
        const val ACTION = "app.guard.action.OPEN"
    }
}
