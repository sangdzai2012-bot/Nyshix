package com.nyshix.app.core

import android.content.Context
import com.nyshix.app.services.NyshixShizuku
import com.nyshix.app.services.NyshixStarter

/** Shell execution: starter (UID 2000) → Shizuku → app UID fallback. */
object ShellRepository {

    private val DANGEROUS = listOf(
        "rm -rf /",
        "rm -rf /*",
        "dd if=",
        "mkfs",
        "> /dev/block/",
        "flash_image",
        "wipe data",
        "reboot recovery",
        "reboot bootloader",
    )

    fun isDangerous(command: String): Boolean {
        val normalized = command.lowercase()
        return DANGEROUS.any { normalized.contains(it) }
    }

    fun execute(context: Context, command: String, confirmed: Boolean = false): ShellOutput {
        if (isDangerous(command) && !confirmed) {
            return ShellOutput(
                exitCode = -1,
                stdout = "",
                stderr = "Dangerous command blocked. Confirm before running.",
                blocked = true,
            )
        }

        val privileged = NyshixStarter.exec(command)
        if (privileged != null) {
            return ShellOutput(
                exitCode = privileged.exitCode,
                stdout = privileged.stdout,
                stderr = privileged.stderr,
                privileged = true,
            )
        }

        if (NyshixShizuku.isGranted()) {
            val output = NyshixShizuku.shell(context.applicationContext, command)
            if (output != null) {
                return ShellOutput(0, output, "", privileged = true)
            }
        }

        return try {
            val process = Runtime.getRuntime().exec(arrayOf("sh", "-c", command))
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            val exit = process.waitFor()
            ShellOutput(exit, stdout, stderr)
        } catch (t: Throwable) {
            ShellOutput(-1, "", t.message ?: "Execution failed")
        }
    }
}
