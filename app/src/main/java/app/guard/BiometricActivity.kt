package app.guard

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.os.Bundle

/**
 * Працює в основному профілі. Робочий профіль не бачить відбитків пальців телефона,
 * тому Guard просить перевірку тут і отримує лише відповідь «так» або «ні».
 */
class BiometricActivity : Activity() {
    private var finished = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val status = FingerprintAuth.status(this)
        if (status != BiometricManager.BIOMETRIC_SUCCESS) {
            done(RESULT_FIRST_USER, status)
            return
        }
        FingerprintAuth.authenticate(
            this,
            onSuccess = { done(RESULT_OK, 0) },
            onFailure = { done(RESULT_CANCELED, 0) },
            onDismiss = { done(RESULT_CANCELED, 0) },
        )
    }

    private fun done(result: Int, status: Int) {
        if (finished) return
        finished = true
        setResult(result, Intent().putExtra(EXTRA_STATUS, status))
        finish()
    }

    companion object {
        const val ACTION = "app.guard.action.BIOMETRIC"
        const val EXTRA_STATUS = "status"
    }
}
