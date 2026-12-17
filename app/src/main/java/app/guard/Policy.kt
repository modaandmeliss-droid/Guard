package app.guard

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.UserManager

enum class Toggle(val label: Int, val default: Boolean) {
    CLIPBOARD(R.string.toggle_clipboard, true),
    CONTACTS(R.string.toggle_contacts, true),
    SCREENSHOTS(R.string.toggle_screenshots, false),
    HIDE_APPS(R.string.toggle_hide_apps, true),
    CLOSE_APPS(R.string.toggle_close_apps, true),
    MANUAL_RESUME(R.string.toggle_manual_resume, true),
}

sealed interface AddResult {
    data object Done : AddResult
    data object Confirm : AddResult
    data class Failed(val reason: String) : AddResult
}

/** Політики робочого профілю. Усе, крім isOwner, працює лише всередині профілю. */
class Policy(private val context: Context) {
    private val dpm = context.getSystemService(DevicePolicyManager::class.java)
    private val users = context.getSystemService(UserManager::class.java)
    private val admin = ComponentName(context, GuardAdminReceiver::class.java)

    val isOwner: Boolean
        get() = dpm.isProfileOwnerApp(context.packageName)

    private val prefs = context.getSharedPreferences("guard_settings", Context.MODE_PRIVATE)

    fun isOn(toggle: Toggle): Boolean = when (toggle) {
        Toggle.HIDE_APPS, Toggle.CLOSE_APPS, Toggle.MANUAL_RESUME -> prefs.getBoolean(toggle.name, toggle.default)
        Toggle.CLIPBOARD -> users.hasUserRestriction(UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE)
        Toggle.CONTACTS -> dpm.getCrossProfileContactsSearchDisabled(admin)
        Toggle.SCREENSHOTS -> dpm.getScreenCaptureDisabled(admin)
    }

    fun set(toggle: Toggle, on: Boolean) {
        if (toggle == Toggle.HIDE_APPS || toggle == Toggle.CLOSE_APPS || toggle == Toggle.MANUAL_RESUME) {
            prefs.edit().putBoolean(toggle.name, on).apply()
            if (toggle == Toggle.HIDE_APPS) {
                if (!on) resumeProtectedApps() else suspendProtectedApps()
            }
            return
        }
        when (toggle) {
            Toggle.CLIPBOARD -> {
                val key = UserManager.DISALLOW_CROSS_PROFILE_COPY_PASTE
                if (on) dpm.addUserRestriction(admin, key) else dpm.clearUserRestriction(admin, key)
            }
            Toggle.CONTACTS -> {
                dpm.setCrossProfileCallerIdDisabled(admin, on)
                dpm.setCrossProfileContactsSearchDisabled(admin, on)
                dpm.setBluetoothContactSharingDisabled(admin, on)
            }
            Toggle.SCREENSHOTS -> dpm.setScreenCaptureDisabled(admin, on)
            Toggle.HIDE_APPS, Toggle.CLOSE_APPS, Toggle.MANUAL_RESUME -> Unit
        }
    }

    fun finishProvisioning() {
        Toggle.entries.forEach { set(it, it.default) }
        SYSTEM_APPS.forEach { runCatching { dpm.enableSystemApp(admin, it) } }
        dpm.setProfileName(admin, "Guard")
        prepareEntry()
        dpm.setProfileEnabled(admin)
    }

    /** Дає основному профілю змогу відкривати Guard без другого значка в списку програм. */
    fun prepareEntry() {
        if (!isOwner) return
        val filter = IntentFilter(OpenActivity.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) }
        runCatching {
            dpm.addCrossProfileIntentFilter(admin, filter, DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED)
            setComponentEnabled(OpenActivity::class.java, true)
        }
        // Біометрію перевіряє основний профіль: тут її екран вимкнено, а запит пересилається туди.
        runCatching {
            val bio = IntentFilter(BiometricActivity.ACTION).apply { addCategory(Intent.CATEGORY_DEFAULT) }
            dpm.addCrossProfileIntentFilter(admin, bio, DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT)
            setComponentEnabled(BiometricActivity::class.java, false)
        }
    }

    /** Викликається лише коли вхід з основного профілю вже спрацював. */
    fun hideProfileLauncher() {
        if (isOwner) runCatching { setComponentEnabled(SetupActivity::class.java, false) }
    }

    private fun setComponentEnabled(cls: Class<*>, enabled: Boolean) {
        val state = if (enabled) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        }
        context.packageManager.setComponentEnabledSetting(ComponentName(context, cls), state, PackageManager.DONT_KILL_APP)
    }

    /** Temporarily pauses third-party launcher apps; Guard itself is never suspended. */
    fun suspendProtectedApps() {
        if (!isOwner || !isOn(Toggle.HIDE_APPS)) return
        val packages = launchableThirdPartyPackages()
        if (packages.isNotEmpty()) runCatching { dpm.setPackagesSuspended(admin, packages.toTypedArray(), true) }
    }

    /** Закриває запущені програми профілю: призупинення зупиняє їх, після чого за потреби знімається. */
    fun closeApps() {
        if (!isOwner || !isOn(Toggle.CLOSE_APPS)) return
        val packages = launchableThirdPartyPackages().toTypedArray()
        if (packages.isEmpty()) return
        runCatching {
            dpm.setPackagesSuspended(admin, packages, true)
            if (!isOn(Toggle.HIDE_APPS)) dpm.setPackagesSuspended(admin, packages, false)
        }
    }

    /** Resumes packages when the vault is unlocked. */
    fun resumeProtectedApps() {
        if (!isOwner) return
        val packages = launchableThirdPartyPackages()
        if (packages.isNotEmpty()) runCatching { dpm.setPackagesSuspended(admin, packages.toTypedArray(), false) }
    }

    /** Resume one package just before launching it from the unlocked Guard session. */
    fun resumePackage(pkg: String) {
        if (isOwner && pkg != context.packageName) runCatching { dpm.setPackagesSuspended(admin, arrayOf(pkg), false) }
    }

    private fun launchableThirdPartyPackages(): List<String> {
        val intent = android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return context.packageManager.queryIntentActivities(intent, 0)
            .map { it.activityInfo.applicationInfo }
            .filter { it.packageName != context.packageName && (it.flags and android.content.pm.ApplicationInfo.FLAG_SYSTEM) == 0 }
            .map { it.packageName }
            .distinct()
    }

    /**
     * Ставить у профіль чисту копію програми з основного профілю. Якщо система не дає зробити це
     * тихо (потрібен власник пристрою), ставимо копію її APK, і система просить підтвердження.
     */
    fun addApp(pkg: String): AddResult {
        if (!isOwner) return AddResult.Failed("not the Guard profile")
        if (isInProfile(pkg)) return AddResult.Done

        val reasons = mutableListOf<String>()
        try {
            if (!dpm.installExistingPackage(admin, pkg)) reasons += "installExistingPackage: false"
        } catch (e: Exception) {
            reasons += e.brief()
        }
        if (isInProfile(pkg)) return AddResult.Done

        try {
            dpm.enableSystemApp(admin, pkg)
        } catch (e: Exception) {
            reasons += e.brief()
        }
        if (isInProfile(pkg)) return AddResult.Done

        val error = ApkInstaller.start(context, pkg)
        if (error != null) return AddResult.Failed((reasons + error).joinToString("; "))
        return AddResult.Confirm
    }

    private fun isInProfile(pkg: String): Boolean = try {
        context.packageManager.getApplicationInfo(pkg, 0)
        true
    } catch (e: PackageManager.NameNotFoundException) {
        false
    }

    private fun Exception.brief() = "${javaClass.simpleName}: ${message.orEmpty().take(120)}"

    /** Для власника профілю це видаляє весь профіль разом з даними. */
    fun wipe() = dpm.wipeData(0)

    private companion object {
        val SYSTEM_APPS = listOf("com.android.vending", "com.google.android.gms", "com.google.android.gsf")
    }
}
