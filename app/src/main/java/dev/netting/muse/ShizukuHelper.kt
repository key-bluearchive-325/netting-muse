package dev.netting.muse

import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuService
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess

/**
 * Optional Shizuku integration. Netting works fully without it; when Shizuku
 * is running and the user authorises Netting, it can grant itself the two
 * permissions that otherwise need a trip through Settings:
 *  - Usage Access (per-app history)
 *  - READ_PHONE_STATE (4G / 5G detection)
 *
 * [binderAlive] / [permissionGranted] are Compose state, updated from
 * Shizuku's binder listeners (registered in MainActivity), so the UI
 * reacts when Shizuku starts or stops while Netting is open.
 */
object ShizukuHelper {
    const val REQUEST_CODE = 1001

    var binderAlive by mutableStateOf(false)
        private set
    var permissionGranted by mutableStateOf(false)
        private set

    fun refreshState() {
        binderAlive = isRunning()
        permissionGranted = hasPermission()
    }

    fun isRunning(): Boolean = try {
        Shizuku.pingBinder()
    } catch (e: Throwable) {
        false
    }

    fun hasPermission(): Boolean = try {
        isRunning() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (e: Throwable) {
        false
    }

    fun requestPermission() {
        try {
            if (isRunning() && !hasPermission()) Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Throwable) {
            // Shizuku not available; the UI falls back to manual settings.
        }
    }

    /**
     * Runs shell commands through Shizuku. Returns a human-readable result.
     * Must be called off the main thread.
     */
    fun grantSelfPermissions(context: Context): String {
        refreshState()
        if (!isRunning()) return "Shizukuが起動していません"
        if (!hasPermission()) return "Shizukuの許可がまだありません"
        val pkg = context.packageName
        val commands = listOf(
            "cmd appops set --uid $pkg GET_USAGE_STATS allow",
            "cmd appops set $pkg GET_USAGE_STATS allow",
            "pm grant $pkg android.permission.READ_PHONE_STATE",
        )
        val results = commands.map { cmd -> cmd to runShell(cmd) }
        val usageOk = hasUsageAccess(context)
        val phoneOk = hasPermission(context, android.Manifest.permission.READ_PHONE_STATE)
        return buildString {
            append(if (usageOk) "使用状況アクセス: 付与済み" else "使用状況アクセス: 付与できませんでした")
            append("\n")
            append(if (phoneOk) "電話権限 (4G/5G): 付与済み" else "電話権限 (4G/5G): 付与できませんでした")
            val failures = results.filter { it.second != 0 }
            if (failures.isNotEmpty() && (!usageOk || !phoneOk)) {
                append("\n失敗: ").append(failures.joinToString { it.first })
            }
        }
    }

    /** Runs a shell command via Shizuku and returns its stdout, or null. */
    fun runShellOutput(command: String): String? {
        return try {
            val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                ?: return null
            val remote: IRemoteProcess = service.newProcess(
                arrayOf("sh", "-c", command), null, null
            ) ?: return null
            val constructor = ShizukuRemoteProcess::class.java
                .getDeclaredConstructor(IRemoteProcess::class.java)
            constructor.isAccessible = true
            val process = constructor.newInstance(remote) as Process
            val out = process.inputStream.bufferedReader().readText()
            process.waitFor()
            out
        } catch (e: Throwable) {
            null
        }
    }

    private fun runShell(command: String): Int {
        return try {
            // Shizuku 13 removed the public Shizuku.newProcess() helper, so go
            // through the service binder directly and wrap the remote process.
            val service = IShizukuService.Stub.asInterface(Shizuku.getBinder())
                ?: return -1
            val remote: IRemoteProcess = service.newProcess(
                arrayOf("sh", "-c", command), null, null
            ) ?: return -1
            val constructor = ShizukuRemoteProcess::class.java
                .getDeclaredConstructor(IRemoteProcess::class.java)
            constructor.isAccessible = true
            val process = constructor.newInstance(remote) as Process
            // Drain output so the process cannot block on a full pipe.
            val drain = Thread {
                try {
                    process.inputStream.bufferedReader().forEachLine { }
                    process.errorStream.bufferedReader().forEachLine { }
                } catch (e: Exception) { /* ignore */ }
            }
            drain.start()
            val code = process.waitFor()
            drain.join(1_000)
            code
        } catch (e: Throwable) {
            -1
        }
    }
}
