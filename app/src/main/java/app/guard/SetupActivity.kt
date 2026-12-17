package app.guard

import android.app.Activity
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.CrossProfileApps
import android.os.Bundle
import android.os.UserHandle
import android.os.UserManager
import android.view.View
import android.widget.Button
import android.widget.TextView
import android.widget.Toast

/**
 * Єдина точка входу. В основному профілі створює Guard або одразу відкриває його, не показуючи
 * власного вікна, а в самому профілі веде просто в сховище.
 */
class SetupActivity : Activity() {
    private var triedOpen = false
    private var uiShown = false

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(Lang.wrap(newBase))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Policy(this).isOwner) {
            startActivity(Intent(this, VaultActivity::class.java))
            finishAndRemoveTask()
            return
        }
        val ours = targetProfile()
        if (ours != null) {
            triedOpen = true
            if (open(ours)) {
                finishAndRemoveTask()
                return
            }
        }
        showSetup()
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !uiShown) return
        val ours = targetProfile()
        if (ours != null && !triedOpen) {
            triedOpen = true
            if (open(ours)) {
                finishAndRemoveTask()
                return
            }
        }
        render(ours)
    }

    private fun targetProfile(): UserHandle? =
        getSystemService(CrossProfileApps::class.java).targetUserProfiles.firstOrNull()

    private fun showSetup() {
        window.setBackgroundDrawableResource(R.color.bg_bottom)
        setContentView(R.layout.activity_setup)
        findViewById<View>(R.id.root).fitSystemBars()
        uiShown = true
        render(targetProfile())
    }

    private fun render(ours: UserHandle?) {
        val dpm = getSystemService(DevicePolicyManager::class.java)
        val profiles = getSystemService(UserManager::class.java).userProfiles
        val desc = findViewById<TextView>(R.id.desc)
        val action = findViewById<Button>(R.id.action)

        action.visibility = View.VISIBLE
        when {
            ours != null -> {
                desc.setText(R.string.setup_ready)
                action.setText(R.string.setup_open)
                action.setOnClickListener { if (open(ours)) finishAndRemoveTask() }
            }
            profiles.size > 1 -> {
                desc.setText(R.string.setup_foreign)
                action.visibility = View.GONE
            }
            !dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE) -> {
                desc.setText(R.string.setup_blocked)
                action.visibility = View.GONE
            }
            else -> {
                desc.setText(R.string.setup_new)
                action.setText(R.string.setup_create)
                action.setOnClickListener { create() }
            }
        }
    }

    private fun create() {
        val intent = Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).putExtra(
            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
            ComponentName(this, GuardAdminReceiver::class.java),
        )
        try {
            startActivityForResult(intent, REQ_PROVISION)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.setup_blocked, Toast.LENGTH_LONG).show()
        }
    }

    private fun open(user: UserHandle): Boolean = openForwarded() || openMain(user)

    /** Основний шлях: намір пересилається в профіль, де відкривається сховище. */
    private fun openForwarded(): Boolean = try {
        startActivity(Intent(OpenActivity.ACTION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }

    /** Запасний: поки профіль не налаштував пересилання (після оновлення зі старої версії). */
    private fun openMain(user: UserHandle): Boolean = try {
        getSystemService(CrossProfileApps::class.java)
            .startMainActivity(ComponentName(this, SetupActivity::class.java), user)
        true
    } catch (e: RuntimeException) {
        Toast.makeText(this, R.string.setup_open_failed, Toast.LENGTH_LONG).show()
        false
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_PROVISION && resultCode != RESULT_OK) {
            Toast.makeText(this, R.string.setup_cancelled, Toast.LENGTH_SHORT).show()
        }
    }

    private companion object {
        const val REQ_PROVISION = 1
    }
}
