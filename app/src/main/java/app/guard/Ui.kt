package app.guard

import android.content.Intent
import android.os.Build
import android.view.View
import android.view.WindowInsets

/** Додає до наявних відступів розміри системних панелей (edge-to-edge). */
fun View.fitSystemBars() {
    val left = paddingLeft
    val top = paddingTop
    val right = paddingRight
    val bottom = paddingBottom
    setOnApplyWindowInsetsListener { view, insets ->
        val bars = insets.getInsets(WindowInsets.Type.systemBars())
        view.setPadding(left + bars.left, top + bars.top, right + bars.right, bottom + bars.bottom)
        WindowInsets.CONSUMED
    }
}

/** Вікно підтвердження, яке система просить показати після PackageInstaller. */
fun Intent.userActionIntent(): Intent? =
    if (Build.VERSION.SDK_INT >= 33) {
        getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
    } else {
        @Suppress("DEPRECATION")
        getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
    }
