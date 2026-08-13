package com.tapwake.app

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

/**
 * Runs shell-level commands through Shizuku, without needing adb/a cable attached.
 * Uses `input keyevent 26` -- the exact same event the OS delivers for a real
 * power-button press -- so screen on/off, and the long-press power menu
 * (restart/shutdown), behave identically to the physical button.
 *
 * IMPORTANT: Shizuku.newProcess() is not part of Shizuku's stable public API
 * surface (it's accessed the same way Shizuku's own official demo app does,
 * via reflection). If a future Shizuku library version renames or removes it,
 * check https://github.com/RikkaApps/Shizuku-API for the current equivalent.
 * This has not been build-verified in a full Android toolchain -- if
 * `newProcess` fails to resolve at runtime, that reflection lookup is the
 * first place to check.
 */
object ShizukuCommandExecutor {

    const val PERMISSION_REQUEST_CODE = 1001

    fun isShizukuAvailable(): Boolean {
        return try {
            Shizuku.pingBinder()
        } catch (e: Throwable) {
            false
        }
    }

    fun hasPermission(): Boolean {
        if (!isShizukuAvailable()) return false
        return try {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        } catch (e: Throwable) {
            false
        }
    }

    fun requestPermission() {
        if (isShizukuAvailable()) {
            try {
                Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            } catch (e: Throwable) {
                e.printStackTrace()
            }
        }
    }

    /** Runs a shell command via Shizuku and waits for it to finish. */
    fun runCommand(vararg command: String): Boolean {
        if (!hasPermission()) return false
        return try {
            val process = invokeNewProcess(command) ?: return false
            process.waitFor()
            true
        } catch (e: Throwable) {
            e.printStackTrace()
            false
        }
    }

    private fun invokeNewProcess(command: Array<out String>): Process? {
        return try {
            val method = Shizuku::class.java.getDeclaredMethod(
                "newProcess",
                Array<String>::class.java,
                Array<String>::class.java,
                String::class.java
            )
            method.isAccessible = true
            method.invoke(null, arrayOf(*command), null, null) as Process
        } catch (e: Throwable) {
            e.printStackTrace()
            null
        }
    }

    /** Equivalent to a single physical press of the power button. */
    fun shortPressPower(): Boolean = runCommand("input", "keyevent", "26")

    /** Equivalent to holding the power button -- brings up the OEM power menu
     *  (Restart / Power off) on Android 11+. */
    fun longPressPower(): Boolean = runCommand("input", "keyevent", "--longpress", "26")
}
