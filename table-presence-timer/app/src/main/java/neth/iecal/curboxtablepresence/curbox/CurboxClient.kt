package neth.iecal.curboxtablepresence.curbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import neth.iecal.curbox.api.ICurboxApi
import org.json.JSONArray

/** Public names from CURBOX_API.md. They are case sensitive. */
object Curbox {
    const val ACTION_BIND = "neth.iecal.curbox.api.BIND"
    const val ACTION_REQUEST_PERMISSION = "neth.iecal.curbox.api.REQUEST_PERMISSION"
    const val ACTION_CHECK = "neth.iecal.curbox.api.CHECK_UNLOCK_CONDITION"
    const val EXTRA_CONDITION_ID = "condition_id"
    const val EXTRA_REQUEST_ID = "request_id"

    /** Provider registration arrived in API version 3. */
    const val MIN_VERSION = 3

    const val OK = "OK"
    const val DENIED = "DENIED"
    const val FAILED = "FAILED"
    const val UNKNOWN_COMMAND = "UNKNOWN_COMMAND"

    /** Our own result when the Binder call itself failed. */
    const val UNREACHABLE = "UNREACHABLE"

    val CONDITION_ID = Regex("[A-Za-z0-9_.]{1,100}")
}

data class CurboxInstall(val packageName: String, val label: String)

sealed interface CurboxState {
    data object NotInstalled : CurboxState
    data class ChooseInstall(val installs: List<CurboxInstall>) : CurboxState
    data class Connecting(val install: CurboxInstall) : CurboxState
    data class Connected(
        val install: CurboxInstall,
        val version: Int,
        val granted: Boolean,
        val canChooseAnother: Boolean,
    ) : CurboxState {
        val supported get() = version >= Curbox.MIN_VERSION
        val ready get() = supported && granted
    }
    data class Unavailable(val install: CurboxInstall, val reason: String) : CurboxState
}

/**
 * One connection to the Curbox API service, owned by a ViewModel with the application context.
 *
 * The chosen installation is remembered: approval, registrations and the caller check in the
 * unlock screen must all use the same one (release and debug Curbox can both be installed).
 */
class CurboxClient(
    private val context: Context,
    private val scope: CoroutineScope,
    private val savedPackage: () -> String?,
    private val savePackage: (String?) -> Unit,
) {
    private val _state = MutableStateFlow<CurboxState>(CurboxState.NotInstalled)
    val state: StateFlow<CurboxState> = _state.asStateFlow()

    @Volatile private var api: ICurboxApi? = null
    private var bindingRequested = false
    private var install: CurboxInstall? = null
    private var installCount = 0

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            api = ICurboxApi.Stub.asInterface(service)
            scope.launch { refresh() }
        }

        override fun onServiceDisconnected(name: ComponentName) {
            // The binding stays requested; Android reconnects it when Curbox restarts.
            api = null
            install?.let { _state.value = CurboxState.Connecting(it) }
        }

        override fun onBindingDied(name: ComponentName) {
            // Curbox was updated or removed. Resolve the installation again.
            disconnect()
            start()
        }

        override fun onNullBinding(name: ComponentName) {
            val current = install
            disconnect()
            if (current != null) {
                _state.value = CurboxState.Unavailable(current, "Curbox refused the connection.")
            }
        }
    }

    fun installations(): List<CurboxInstall> {
        val pm = context.packageManager
        return pm.queryIntentServices(Intent(Curbox.ACTION_BIND), 0)
            .distinctBy { it.serviceInfo.packageName }
            .map { CurboxInstall(it.serviceInfo.packageName, it.loadLabel(pm).toString()) }
    }

    /** Find Curbox and connect to the remembered installation, or ask which one to use. */
    fun start() {
        if (bindingRequested) return
        val installs = installations()
        installCount = installs.size
        val saved = savedPackage()
        val chosen = installs.firstOrNull { it.packageName == saved }
            ?: installs.singleOrNull()
        when {
            installs.isEmpty() -> _state.value = CurboxState.NotInstalled
            chosen != null -> connect(chosen)
            else -> _state.value = CurboxState.ChooseInstall(installs)
        }
    }

    fun choose(choice: CurboxInstall) {
        disconnect()
        connect(choice)
    }

    /** Forget the chosen installation and offer the list again. */
    fun chooseAgain() {
        disconnect()
        install = null
        savePackage(null)
        val installs = installations()
        installCount = installs.size
        _state.value = if (installs.isEmpty()) CurboxState.NotInstalled else CurboxState.ChooseInstall(installs)
    }

    private fun connect(target: CurboxInstall) {
        install = target
        savePackage(target.packageName)
        _state.value = CurboxState.Connecting(target)
        try {
            bindingRequested = context.bindService(
                Intent(Curbox.ACTION_BIND).setPackage(target.packageName),
                connection,
                Context.BIND_AUTO_CREATE,
            )
            if (!bindingRequested) _state.value = CurboxState.Unavailable(target, "Curbox's API service couldn't be started.")
        } catch (e: SecurityException) {
            bindingRequested = false
            _state.value = CurboxState.Unavailable(target, "Android blocked the connection to Curbox.")
        }
    }

    fun disconnect() {
        if (bindingRequested) {
            runCatching { context.unbindService(connection) }
            bindingRequested = false
        }
        api = null
    }

    val selectedPackage get() = install?.packageName

    /** Re-read the version and whether the user has approved this app. */
    suspend fun refresh() {
        val target = install ?: return
        val remote = api ?: return
        val result = withContext(Dispatchers.IO) {
            runCatching { remote.apiVersion() to remote.isGranted }
        }
        _state.value = result.fold(
            onSuccess = { (version, granted) ->
                CurboxState.Connected(target, version, granted, installCount > 1)
            },
            onFailure = { CurboxState.Unavailable(target, "Lost the connection to Curbox.") },
        )
    }

    suspend fun execute(command: String, args: Bundle): String {
        val remote = api ?: return Curbox.UNREACHABLE
        return withContext(Dispatchers.IO) {
            runCatching { remote.execute(command, args) }.getOrNull() ?: Curbox.UNREACHABLE
        }
    }

    suspend fun register(id: String, label: String, activityClass: String): String =
        execute("REGISTER_UNLOCK_CONDITION", Bundle().apply {
            putString("id", id)
            putString("label", label)
            putString("activity", activityClass)
        })

    suspend fun unregister(id: String): String =
        execute("REMOVE_UNLOCK_CONDITION", Bundle().apply { putString("id", id) })

    /** IDs Curbox currently offers from this app, or null when it can't be read. */
    suspend fun registeredIds(ownPackage: String): Set<String>? {
        val remote = api ?: return null
        val raw = withContext(Dispatchers.IO) {
            runCatching { remote.list("UNLOCK_CONDITIONS") }.getOrNull()
        } ?: return null
        return runCatching {
            val array = JSONArray(raw)
            buildSet {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    if (item.optString("packageName") == ownPackage) add(item.getString("id"))
                }
            }
        }.getOrNull()
    }
}
