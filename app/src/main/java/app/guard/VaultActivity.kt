package app.guard

import android.app.Activity
import android.app.AlertDialog
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.GridView
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.Executors

/** Головний екран Guard: пароль, три вкладки (фото, файли, програми), пошук і «+». */
class VaultActivity : Activity() {
    private enum class Tab(val id: Int) {
        PHOTOS(R.id.tab_photos),
        FILES(R.id.tab_files),
        APPS(R.id.tab_apps),
    }

    private val io = Executors.newSingleThreadExecutor()
    private val adapter by lazy { GridAdapter(this) }
    private lateinit var policy: Policy

    private lateinit var main: View
    private lateinit var lock: View
    private lateinit var lockTitle: TextView
    private lateinit var passField: EditText
    private lateinit var repeatField: EditText
    private lateinit var errorView: TextView
    private lateinit var submitButton: Button
    private lateinit var fingerprintButton: Button
    private lateinit var forgotButton: View
    private var fingerprintCancellation: CancellationSignal? = null

    private lateinit var barTitle: TextView
    private lateinit var queryField: EditText
    private lateinit var empty: TextView
    private lateinit var fab: View
    private lateinit var look: Look
    private lateinit var pill: View
    private lateinit var indicator: View
    private lateinit var panelView: View
    private lateinit var wallpaperView: ImageView
    private lateinit var wallpaperDim: View
    private lateinit var settingsHost: FrameLayout
    private var settingsView: SettingsView? = null

    private var tab = Tab.APPS
    private var picking = false
    private var searching = false
    private var changing = false
    private var unlocked = false
    private var leftAt = 0L
    private var all: List<Tile> = emptyList()
    private var launchingExternal = false
    private var adding = false
    private val handler = Handler(Looper.getMainLooper())
    private val autoClose = Runnable { policy.closeApps() }

    private val creating: Boolean
        get() = changing || !Credentials.exists(this)

    private val settingsActions = object : SettingsView.Actions {
        override fun close() = closeSettings()
        override fun lookChanged() = applyLook()
        override fun pickWallpaper() = this@VaultActivity.pickWallpaper()
        override fun changePassword() = verifyOldPasswordBeforeChange()
        override fun lockNow() {
            hideSettings()
            policy.closeApps()
            finish()
        }

        override fun deleteGuard() = confirmDelete()
    }

    private val packages = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (unlocked && tab == Tab.APPS && !picking) refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        setContentView(R.layout.activity_vault)
        policy = Policy(this)
        policy.prepareEntry()

        findViewById<View>(R.id.content).fitSystemBars()
        look = Look(this)
        main = findViewById(R.id.main)
        lock = findViewById(R.id.lock)
        lockTitle = findViewById(R.id.lock_title)
        passField = findViewById(R.id.pass)
        repeatField = findViewById(R.id.pass2)
        errorView = findViewById(R.id.error)
        submitButton = findViewById(R.id.submit)
        fingerprintButton = findViewById(R.id.fingerprint)
        forgotButton = findViewById(R.id.forgot)
        barTitle = findViewById(R.id.bar_title)
        queryField = findViewById(R.id.query)
        empty = findViewById(R.id.empty)
        fab = findViewById(R.id.fab)
        pill = findViewById(R.id.pill)
        indicator = findViewById(R.id.tab_indicator)
        panelView = findViewById(R.id.panel)
        wallpaperView = findViewById(R.id.wallpaper)
        wallpaperDim = findViewById(R.id.wallpaper_dim)
        settingsHost = findViewById(R.id.settings_host)

        bindLock()
        bindMain()
        applyLook()
    }

    private fun bindLock() {
        submitButton.setOnClickListener { submit() }
        fingerprintButton.setOnClickListener { startFingerprint() }
        forgotButton.setOnClickListener { confirmForgot() }
        val done = TextView.OnEditorActionListener { _, _, _ -> submit(); true }
        passField.setOnEditorActionListener(done)
        repeatField.setOnEditorActionListener(done)
    }

    private fun bindMain() {
        findViewById<GridView>(R.id.grid).also { grid ->
            grid.adapter = adapter
            grid.setOnItemClickListener { _, _, position, _ -> open(adapter.getItem(position)) }
            grid.setOnItemLongClickListener { _, _, position, _ ->
                if (!picking) showTileMenu(adapter.getItem(position))
                !picking
            }
        }
        Tab.entries.forEach { t -> findViewById<View>(t.id).setOnClickListener { selectTab(t) } }
        findViewById<View>(R.id.back).setOnClickListener { onBackPressed() }
        findViewById<View>(R.id.search).setOnClickListener { if (searching) closeSearch() else openSearch() }
        findViewById<View>(R.id.menu).setOnClickListener { openSettings() }
        pill.addOnLayoutChangeListener { _, left, _, right, _, oldLeft, _, oldRight, _ ->
            if (right - left != oldRight - oldLeft) moveIndicator(false)
        }
        fab.setOnClickListener {
            when (tab) {
                Tab.APPS -> startPicking()
                Tab.PHOTOS -> pickFiles(mediaOnly = true)
                Tab.FILES -> pickFiles(mediaOnly = false)
            }
        }
        queryField.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = applyFilter()
            override fun afterTextChanged(s: Editable?) = Unit
        })
    }

    override fun onResume() {
        super.onResume()
        if (launchingExternal) {
            launchingExternal = false
            policy.suspendProtectedApps()
            refresh()
        }
    }

    override fun onStart() {
        super.onStart()
        handler.removeCallbacks(autoClose)
        val filter = IntentFilter(Intent.ACTION_PACKAGE_ADDED).apply {
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(packages, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(packages, filter)
        }

        if (!unlocked || SystemClock.elapsedRealtime() - leftAt > LOCK_DELAY_MS) {
            unlocked = false
            showLock()
        } else if (lock.visibility != View.VISIBLE) {
            showMain()
        }
    }

    override fun onStop() {
        super.onStop()
        if (!launchingExternal && unlocked) policy.suspendProtectedApps()
        if (!launchingExternal) {
            if (isFinishing) policy.closeApps() else if (unlocked) handler.postDelayed(autoClose, LOCK_DELAY_MS)
        }
        unregisterReceiver(packages)
        leftAt = SystemClock.elapsedRealtime()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoClose)
        fingerprintCancellation?.cancel()
        io.shutdown()
        adapter.release()
        super.onDestroy()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            lock.visibility == View.VISIBLE && changing -> {
                changing = false
                lock.visibility = View.GONE
                main.visibility = View.VISIBLE
            }
            settingsHost.visibility == View.VISIBLE -> closeSettings()
            searching -> closeSearch()
            picking -> stopPicking()
            else -> super.onBackPressed()
        }
    }

    // --- пароль ---

    private fun showLock() {
        if (!changing) hideSettings()
        policy.closeApps()
        policy.suspendProtectedApps()
        val create = creating
        lockTitle.setText(if (create) R.string.lock_create else R.string.lock_enter)
        submitButton.setText(if (create) R.string.lock_save else R.string.lock_open)
        repeatField.visibility = if (create) View.VISIBLE else View.GONE
        val biometric = !create && FingerprintAuth.isAvailable(this)
        fingerprintButton.visibility = if (biometric) View.VISIBLE else View.GONE
        forgotButton.visibility = if (create) View.GONE else View.VISIBLE
        passField.text.clear()
        repeatField.text.clear()
        errorView.text = ""
        main.visibility = View.INVISIBLE
        lock.visibility = View.VISIBLE
        passField.requestFocus()
        if (biometric) {
            startFingerprint()
        } else {
            passField.post {
                getSystemService(InputMethodManager::class.java).showSoftInput(passField, InputMethodManager.SHOW_IMPLICIT)
            }
        }
    }

    private fun startFingerprint() {
        errorView.text = ""
        fingerprintCancellation?.cancel()
        fingerprintCancellation = FingerprintAuth.authenticate(this, { runOnUiThread { unlock() } }, { message ->
            runOnUiThread { errorView.text = message }
        })
    }

    private fun confirmForgot() {
        AlertDialog.Builder(this)
            .setTitle(R.string.forgot_title)
            .setMessage(R.string.forgot_message)
            .setPositiveButton(R.string.forgot_confirm) { _, _ -> policy.wipe() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun submit() {
        val password = passField.text.toString()
        if (creating) {
            when {
                password.length < MIN_PASSWORD -> errorView.setText(R.string.err_short)
                password != repeatField.text.toString() -> errorView.setText(R.string.err_mismatch)
                else -> {
                    Credentials.set(this, password)
                    FingerprintAuth.resetAfterPassword()
                    unlock()
                }
            }
            return
        }

        val wait = Credentials.waitMs(this)
        when {
            wait > 0 -> errorView.text = getString(R.string.err_wait, (wait / 1000 + 1).toInt())
            Credentials.check(this, password) -> {
                FingerprintAuth.resetAfterPassword()
                unlock()
            }
            else -> {
                errorView.setText(R.string.err_wrong)
                passField.text.clear()
            }
        }
    }

    private fun unlock() {
        policy.resumeProtectedApps()
        unlocked = true
        changing = false
        leftAt = SystemClock.elapsedRealtime()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(passField.windowToken, 0)
        lock.visibility = View.GONE
        showMain()
        if (settingsHost.visibility != View.VISIBLE) {
            main.alpha = 0f
            main.animate().alpha(1f).setDuration(240).start()
        }
    }

    private fun showMain() {
        main.visibility = View.VISIBLE
        updateChrome()
        refresh()
    }

    // --- вміст ---

    private fun refresh() {
        val wantedTab = tab
        val wantedPicking = picking
        io.execute {
            val list: List<Tile> = when {
                wantedPicking -> candidates()
                wantedTab == Tab.APPS -> installed()
                wantedTab == Tab.PHOTOS -> Store.list(this, Store.PHOTOS)
                else -> Store.list(this, Store.FILES)
            }
            runOnUiThread {
                if (wantedTab == tab && wantedPicking == picking) {
                    all = list
                    applyFilter()
                }
            }
        }
    }

    private fun applyFilter() {
        val query = queryField.text.toString().trim()
        val shown = if (query.isEmpty()) all else all.filter { it.label.contains(query, ignoreCase = true) }
        adapter.items = shown
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        empty.setText(
            when {
                query.isNotEmpty() -> R.string.empty_search
                picking -> R.string.empty_pick
                tab == Tab.PHOTOS -> R.string.empty_photos
                tab == Tab.FILES -> R.string.empty_files
                else -> R.string.empty_apps
            },
        )
    }

    private fun installed(): List<Tile> {
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        val found = packageManager.queryIntentActivities(query, 0)
        return found
            .filter { it.activityInfo.packageName != packageName }
            .map { appTile(it) }
            .sortedBy { it.label.lowercase() }
    }

    /**
     * Програми основного профілю, яких у Guard ще немає. Запит за активностями повертає тут лише
     * системні програми, тому програми користувача беремо зі списку всіх пакетів, відомих системі.
     */
    @Suppress("DEPRECATION")
    private fun candidates(): List<Tile> {
        val found = LinkedHashMap<String, AppTile>()

        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        packageManager.queryIntentActivities(query, PackageManager.MATCH_UNINSTALLED_PACKAGES)
            .filter { !isInProfile(it.activityInfo.applicationInfo) }
            .forEach { found.getOrPut(it.activityInfo.packageName) { appTile(it) } }

        for (info in packageManager.getInstalledApplications(PackageManager.MATCH_UNINSTALLED_PACKAGES)) {
            val pkg = info.packageName
            if (pkg == packageName || pkg in found || isInProfile(info) || !info.enabled) continue
            val system = (info.flags and ApplicationInfo.FLAG_SYSTEM) != 0
            val updated = (info.flags and ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0
            if (system && !updated) continue
            val entry = launchActivity(pkg) ?: continue
            runCatching {
                found[pkg] = AppTile(
                    label = packageManager.getApplicationLabel(info).toString(),
                    icon = packageManager.getApplicationIcon(info),
                    pkg = pkg,
                    component = entry,
                )
            }
        }
        return found.values.sortedBy { it.label.lowercase() }
    }

    private fun isInProfile(info: ApplicationInfo) = (info.flags and ApplicationInfo.FLAG_INSTALLED) != 0

    /** Перша доступна ззовні активність пакета; null, якщо це лише сервіс чи бібліотека. */
    @Suppress("DEPRECATION")
    private fun launchActivity(pkg: String): ComponentName? {
        val flags = PackageManager.GET_ACTIVITIES or PackageManager.MATCH_UNINSTALLED_PACKAGES
        val activities = runCatching { packageManager.getPackageInfo(pkg, flags).activities }.getOrNull().orEmpty()
        val main = activities.firstOrNull { it.exported && it.enabled } ?: return null
        return ComponentName(pkg, main.name)
    }

    private fun appTile(info: ResolveInfo): AppTile {
        val activity = info.activityInfo
        return AppTile(
            label = info.loadLabel(packageManager).toString(),
            icon = info.loadIcon(packageManager),
            pkg = activity.packageName,
            component = ComponentName(activity.packageName, activity.name),
        )
    }

    // --- вкладки, пошук, режим додавання ---

    private fun selectTab(target: Tab) {
        if (target == tab) return
        animateTabChange(if (target.ordinal > tab.ordinal) 1 else -1)
        tab = target
        picking = false
        closeSearch()
        updateChrome(animate = true)
        refresh()
    }

    private fun startPicking() {
        picking = true
        closeSearch()
        updateChrome()
        refresh()
    }

    private fun stopPicking() {
        picking = false
        closeSearch()
        updateChrome()
        refresh()
    }

    private fun openSearch() {
        searching = true
        updateChrome()
        queryField.requestFocus()
        getSystemService(InputMethodManager::class.java).showSoftInput(queryField, InputMethodManager.SHOW_IMPLICIT)
    }

    private fun closeSearch() {
        searching = false
        queryField.text.clear()
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(queryField.windowToken, 0)
        updateChrome()
    }

    private fun animateTabChange(direction: Int) {
        val grid = findViewById<GridView>(R.id.grid)
        val shift = 36 * resources.displayMetrics.density
        grid.animate().cancel()
        grid.animate().alpha(0f).translationX(-direction * shift).setDuration(110).withEndAction {
            grid.translationX = direction * shift
            grid.animate().alpha(1f).translationX(0f).setDuration(240)
                .setInterpolator(DecelerateInterpolator(1.5f)).start()
        }.start()
    }

    private fun moveIndicator(animate: Boolean) {
        val width = (pill.width - pill.paddingLeft - pill.paddingRight) / Tab.entries.size
        if (width <= 0) return
        if (indicator.layoutParams.width != width) {
            indicator.layoutParams = indicator.layoutParams.apply { this.width = width }
        }
        val target = tab.ordinal * width.toFloat()
        indicator.animate().cancel()
        if (animate) {
            indicator.animate().translationX(target).setDuration(260)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()
        } else {
            indicator.translationX = target
        }
    }

    private fun applyLook() {
        findViewById<View>(R.id.root).background = look.background()
        panelView.background = look.panel()
        pill.background = look.pill()
        indicator.background = look.indicator()
        fab.background = look.accentSurface(20f)
        lock.setBackgroundColor(look.bgBottom)

        if (look.hasWallpaper) {
            io.execute {
                val bitmap = look.loadWallpaper()
                runOnUiThread {
                    if (bitmap != null) {
                        wallpaperView.setImageBitmap(bitmap)
                        wallpaperView.visibility = View.VISIBLE
                        wallpaperDim.visibility = View.VISIBLE
                        if (Build.VERSION.SDK_INT >= 31) {
                            wallpaperView.setRenderEffect(
                                if (look.glass) RenderEffect.createBlurEffect(24f, 24f, Shader.TileMode.CLAMP) else null,
                            )
                        }
                    }
                }
            }
        } else {
            wallpaperView.setImageDrawable(null)
            wallpaperView.visibility = View.GONE
            wallpaperDim.visibility = View.GONE
        }
    }

    private fun openSettings() {
        val screen = SettingsView(this, look, policy, settingsActions)
        settingsView = screen
        val shift = 48 * resources.displayMetrics.density
        settingsHost.removeAllViews()
        settingsHost.addView(screen.view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        settingsHost.animate().cancel()
        settingsHost.visibility = View.VISIBLE
        settingsHost.alpha = 0f
        settingsHost.translationX = shift
        settingsHost.animate().alpha(1f).translationX(0f).setDuration(260)
            .setInterpolator(DecelerateInterpolator(1.5f)).start()
        main.animate().alpha(0f).setDuration(200).start()
    }

    private fun closeSettings() {
        val shift = 48 * resources.displayMetrics.density
        settingsHost.animate().alpha(0f).translationX(shift).setDuration(200).withEndAction { hideSettings() }.start()
        main.animate().alpha(1f).setDuration(220).start()
    }

    /** Закриває налаштування одразу, без анімації. */
    private fun hideSettings() {
        settingsHost.animate().cancel()
        settingsHost.visibility = View.GONE
        settingsHost.removeAllViews()
        settingsView = null
        main.animate().cancel()
        main.alpha = 1f
    }

    private fun pickWallpaper() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        startActivityForResult(intent, REQ_WALLPAPER)
    }

    private fun updateChrome(animate: Boolean = false) {
        barTitle.visibility = if (searching) View.GONE else View.VISIBLE
        barTitle.text = if (picking) getString(R.string.pick_title) else ""
        queryField.visibility = if (searching) View.VISIBLE else View.GONE
        fab.visibility = if (picking) View.GONE else View.VISIBLE
        Tab.entries.forEach { t -> findViewById<View>(t.id).alpha = if (t == tab) 1f else 0.62f }
        moveIndicator(animate)
    }

    // --- дії ---

    private fun open(tile: Tile) {
        when (tile) {
            is AppTile -> if (picking) addApp(tile) else launch(tile)
            is FileTile -> view(tile)
        }
    }

    private fun addApp(tile: AppTile) {
        if (adding) return
        adding = true
        io.execute {
            val result = policy.addApp(tile.pkg)
            runOnUiThread {
                adding = false
                when (result) {
                    AddResult.Done -> stopPicking()
                    AddResult.Confirm -> {
                        launchingExternal = true
                        toast(R.string.add_confirm)
                        stopPicking()
                    }
                    is AddResult.Failed -> toast(getString(R.string.add_failed_reason, result.reason))
                }
            }
        }
    }

    private fun launch(tile: AppTile) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(tile.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            policy.resumePackage(tile.pkg)
            launchingExternal = true
            startActivity(intent)
        } catch (e: RuntimeException) {
            launchingExternal = false
            policy.suspendProtectedApps()
            refresh()
        }
    }

    private fun view(tile: FileTile) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Store.contentUri(tile.file), tile.mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            val target = packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
            if (target != null) policy.resumePackage(target)
            launchingExternal = target != null
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            launchingExternal = false
            policy.suspendProtectedApps()
            toast(R.string.no_viewer)
        }
    }

    private fun showTileMenu(tile: Tile) {
        when (tile) {
            is AppTile -> AlertDialog.Builder(this)
                .setTitle(tile.label)
                .setItems(arrayOf(getString(R.string.app_info), getString(R.string.remove))) { _, which ->
                    if (which == 0) {
                        val uri = Uri.fromParts("package", tile.pkg, null)
                        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, uri))
                    } else {
                        uninstall(tile.pkg)
                    }
                }
                .show()
            is FileTile -> AlertDialog.Builder(this)
                .setMessage(getString(R.string.file_delete_msg, tile.label))
                .setPositiveButton(R.string.remove) { _, _ ->
                    tile.file.delete()
                    refresh()
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    /** Видалення з профілю стирає програму разом з усіма її даними. */
    private fun uninstall(pkg: String) {
        val callback = PendingIntent.getBroadcast(
            this,
            0,
            Intent(this, UninstallReceiver::class.java),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        packageManager.packageInstaller.uninstall(pkg, callback.intentSender)
    }

    private fun pickFiles(mediaOnly: Boolean) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            .setType("*/*")
        if (mediaOnly) intent.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        startActivityForResult(intent, REQ_FILES)
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        when (requestCode) {
            REQ_FILES -> importFiles(data)
            REQ_WALLPAPER -> {
                val uri = data.data ?: return
                io.execute {
                    val saved = look.saveWallpaper(uri)
                    runOnUiThread {
                        if (saved) {
                            applyLook()
                            settingsView?.render()
                        } else {
                            toast(R.string.wallpaper_failed)
                        }
                    }
                }
            }
        }
    }

    private fun importFiles(data: Intent) {
        val clip = data.clipData
        val uris = if (clip != null) List(clip.itemCount) { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        io.execute {
            val added = uris.count { runCatching { Store.add(this, it) }.isSuccess }
            runOnUiThread {
                toast(getString(R.string.added_files, added))
                refresh()
            }
        }
    }

    // --- пароль і видалення ---

    private fun verifyOldPasswordBeforeChange() {
        val field = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            hint = getString(R.string.hint_password)
        }
        AlertDialog.Builder(this)
            .setTitle(R.string.verify_old_password)
            .setView(field)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val value = field.text.toString()
                if (Credentials.waitMs(this) > 0 || !Credentials.check(this, value)) {
                    toast(R.string.err_wrong)
                } else {
                    changing = true
                    showLock()
                }
            }
            .show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle(R.string.delete_title)
            .setMessage(R.string.delete_message)
            .setPositiveButton(R.string.remove) { _, _ -> policy.wipe() }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun toast(res: Int): Unit = toast(getString(res))

    private fun toast(text: CharSequence): Unit = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private companion object {
        const val REQ_FILES = 1
        const val REQ_WALLPAPER = 2
        const val LOCK_DELAY_MS = 60_000L
        const val MIN_PASSWORD = 8
    }
}
