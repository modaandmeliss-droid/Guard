package app.guard

import android.content.Context
import android.util.Base64
import android.os.SystemClock
import android.provider.Settings
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Пароль Guard: зберігається лише як PBKDF2-хеш із сіллю, після 5 помилок вхід тимчасово блокується. */
object Credentials {
    private const val ITERATIONS = 600_000
    private const val FREE_ATTEMPTS = 5
    private const val STEP_MS = 30_000L
    private const val MAX_WAIT_MS = 600_000L

    // Хеші без збереженої кількості ітерацій (старі версії) пробуємо з типовими значеннями.
    private val LEGACY_ITERATIONS = listOf(600_000, 310_000, 210_000, 120_000, 100_000, 65_536, 50_000, 20_000, 10_000)

    private fun prefs(context: Context) = context.getSharedPreferences("auth", Context.MODE_PRIVATE)

    fun exists(context: Context) = prefs(context).contains("hash")

    fun set(context: Context, password: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        prefs(context).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", Base64.encodeToString(derive(password, salt, ITERATIONS), Base64.NO_WRAP))
            .putInt("iter", ITERATIONS)
            .putInt("fails", 0)
            .putLong("until", 0L)
            .putInt("boot", bootCount(context))
            .apply()
    }

    fun waitMs(context: Context): Long {
        val p = prefs(context)
        if (p.getInt("boot", -1) != bootCount(context)) {
            p.edit().putLong("until", 0L).putInt("boot", bootCount(context)).apply()
            return 0L
        }
        return (p.getLong("until", 0L) - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
    }

    fun check(context: Context, password: String): Boolean {
        val prefs = prefs(context)
        val expected = Base64.decode(prefs.getString("hash", null) ?: return false, Base64.NO_WRAP)
        val saltText = prefs.getString("salt", null)
        val matchedIterations = matches(password, expected, saltText, prefs.getInt("iter", 0))

        if (matchedIterations != null) {
            if (matchedIterations != ITERATIONS) {
                // Старий формат хеша: тихо переводимо на поточний, пароль лишається тим самим.
                set(context, password)
            } else {
                prefs.edit().putInt("iter", ITERATIONS).putInt("fails", 0).putLong("until", 0L).putInt("boot", bootCount(context)).apply()
            }
            return true
        }
        val fails = prefs.getInt("fails", 0) + 1
        val delay = if (fails >= FREE_ATTEMPTS) minOf((fails - FREE_ATTEMPTS + 1) * STEP_MS, MAX_WAIT_MS) else 0L
        prefs.edit().putInt("fails", fails)
            .putLong("until", SystemClock.elapsedRealtime() + delay)
            .putInt("boot", bootCount(context)).apply()
        return false
    }

    /** Повертає кількість ітерацій, з якою збігся хеш (0 для хеша без солі), або null. */
    private fun matches(password: String, expected: ByteArray, saltText: String?, storedIterations: Int): Int? {
        if (saltText == null) {
            // Найстаріший формат: SHA-256 без солі.
            val plain = MessageDigest.getInstance("SHA-256").digest(password.toByteArray())
            return if (MessageDigest.isEqual(plain, expected)) 0 else null
        }
        val salt = Base64.decode(saltText, Base64.NO_WRAP)
        val candidates = if (storedIterations > 0) listOf(storedIterations) else LEGACY_ITERATIONS
        return candidates.firstOrNull { MessageDigest.isEqual(derive(password, salt, it), expected) }
    }

    private fun bootCount(context: Context): Int =
        Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)

    private fun derive(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
