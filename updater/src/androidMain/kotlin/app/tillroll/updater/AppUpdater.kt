package app.tillroll.updater

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import app.tillroll.shared.update.AppUpdates
import app.tillroll.shared.update.UpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/**
 * The self-updater (ADR 0140). [baseUrl] is the repository's releases URL with a trailing slash
 * (`https://github.com/cef62/tillroll/releases/`); the update check in CI points it at a local server instead.
 * One instance per process ([get]), so the install result from [InstallReceiver] reaches the same state.
 */
class AppUpdater private constructor(
    private val context: Context,
    private val baseUrl: String,
    private val bundledRules: () -> ByteArray,
    private val acceptRules: (String) -> Boolean,
) : AppUpdates {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val updateUrl = "${baseUrl}latest/download/update.json"
    private val rulesUrl = "${baseUrl}download/rules/rules.json"
    private val cache = File(context.cacheDir, "update")

    @Volatile private var found: UpdateFile? = null

    private val store: RulesStore by lazy {
        RulesStore(File(context.filesDir, "rules"), bundledRules, ownPublicKeys(context), acceptRules)
    }

    @Volatile private var rulesInUse: Rules.Loaded? = null

    /**
     * The parsing rules in use (ADR 0141), cached: the signature is checked when the cache fills, at the first call
     * and after each refresh, not on every read. Callers compare [Rules.Loaded.version] to notice a refresh.
     */
    fun rules(): Rules.Loaded =
        rulesInUse ?: synchronized(store) { rulesInUse ?: store.current().also { rulesInUse = it } }

    override val appVersion: String = installedVersionName(context)
    override val state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    private val rulesState = MutableStateFlow(0)

    /**
     * The system's confirmation dialog, waiting for the activity to start it. A broadcast receiver may not start an
     * activity while the app is in the background (API 29+), so MainActivity starts it once resumed.
     */
    val pendingConfirm = MutableStateFlow<Intent?>(null)

    /** The installer session of the current try; [InstallReceiver] ignores results of abandoned ones. */
    @Volatile internal var session = -1
        private set
    override val rulesVersion: StateFlow<Int> get() = rulesState

    init {
        // An APK left from an install that never finished; the next install downloads afresh.
        cache.deleteRecursively()
        scope.launch { publishRulesVersion() }
    }

    override fun check() {
        if (busy()) return
        forgetSession()
        state.value = UpdateState.Checking
        scope.launch {
            refreshRules()
            state.value =
                try {
                    val text = fetch(updateUrl, 64 * 1024).decodeToString()
                    val update = parseUpdateFile(text, installedVersionCode(context), "${baseUrl}download/")
                    found = update
                    if (update == null) UpdateState.UpToDate else UpdateState.Available(update.version)
                } catch (e: Exception) {
                    failure(e)
                }
        }
    }

    override fun install() {
        val update = found ?: return check()
        if (busy()) return
        forgetSession()
        state.value = UpdateState.Downloading(update.version)
        val downloading = state.value
        scope.launch {
            try {
                cache.mkdirs()
                val apk = File(cache, "tillroll-${update.versionCode}.apk")
                downloadVerified(update.url, apk, update.size, update.sha256)
                try {
                    checkApk(context, apk, update.versionCode)
                    commit(apk)
                } finally {
                    apk.delete()
                }
                // Only from Downloading: a fast installer result (InstallReceiver) may already have set the state.
                state.compareAndSet(downloading, UpdateState.Installing)
            } catch (e: Exception) {
                state.value = failure(e)
            }
        }
    }

    /** Best effort: a rules failure never blocks the app update. */
    private fun refreshRules() {
        try {
            val bytes = fetch(rulesUrl, Rules.MAX_BYTES)
            val sig = fetch("$rulesUrl.sig", 4096)
            val result = store.install(bytes, sig)
            Log.i(TAG, "rules refresh: $result")
        } catch (e: IOException) {
            Log.w(TAG, "rules refresh failed: ${e.message}")
        }
        // Under the same lock as the first fill, so a slow first fill cannot overwrite the refreshed rules.
        synchronized(store) { rulesInUse = store.current() }
        publishRulesVersion()
    }

    // Under the store lock, so the first load cannot publish an older version after a refresh did.
    private fun publishRulesVersion() = synchronized(store) { rulesState.value = rules().version }

    /** Hands the APK to the system installer, which asks the user to confirm (InstallReceiver opens the dialog). */
    private fun commit(apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        params.setSize(apk.length())
        // Sessions left by an earlier try (dialog dismissed, process died): only one update is staged at a time.
        installer.mySessions.forEach { runCatching { installer.abandonSession(it.sessionId) } }
        val id = installer.createSession(params)
        session = id
        installer.openSession(id).use { session ->
            try {
                apk.inputStream().use { input ->
                    session.openWrite("base.apk", 0, apk.length()).use { out ->
                        input.copyTo(out)
                        session.fsync(out)
                    }
                }
                val intent = Intent(context, InstallReceiver::class.java).setPackage(context.packageName)
                // Mutable: the installer adds the status extras.
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(context, id, intent, flags)
                session.commit(pending.intentSender)
            } catch (e: Exception) {
                session.abandon()
                throw e
            }
        }
    }

    internal fun installFailed(message: String?) {
        Log.w(TAG, "install failed: $message")
        pendingConfirm.value = null
        state.value = UpdateState.Failed(UpdateState.Reason.NotInstalled)
    }

    // Before a new try: late results of the previous session must not reach it.
    private fun forgetSession() {
        session = -1
        pendingConfirm.value = null
    }

    // Installing is not busy: a dismissed installer dialog may send no result, and the user must be able to retry.
    private fun busy() = state.value.let { it is UpdateState.Checking || it is UpdateState.Downloading }

    private fun failure(e: Exception): UpdateState {
        Log.w(TAG, "update failed", e)
        return UpdateState.Failed(
            when (e) {
                is UpdateRejected -> UpdateState.Reason.Rejected
                is IOException -> UpdateState.Reason.Network
                else -> UpdateState.Reason.NotInstalled
            },
        )
    }

    companion object {
        private const val TAG = "TillrollUpdater"

        @Volatile private var instance: AppUpdater? = null

        /** [acceptRules]: the parsers' check of a rules file's full text (see [RulesStore]). */
        fun get(
            context: Context,
            baseUrl: String,
            bundledRules: () -> ByteArray,
            acceptRules: (String) -> Boolean = { true },
        ): AppUpdater =
            instance ?: synchronized(this) {
                instance
                    ?: AppUpdater(context.applicationContext, baseUrl, bundledRules, acceptRules).also { instance = it }
            }

        internal fun current(): AppUpdater? = instance
    }
}
