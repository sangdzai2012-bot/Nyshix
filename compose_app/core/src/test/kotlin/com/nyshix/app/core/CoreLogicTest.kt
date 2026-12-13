package com.nyshix.app.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreLogicTest {

    @Test
    fun dangerousCommandsAreDetectedCaseInsensitively() {
        assertTrue(ShellRepository.isDangerous("rm -rf /"))
        assertTrue(ShellRepository.isDangerous("SU -c 'DD IF=/dev/zero'"))
        assertTrue(ShellRepository.isDangerous("reboot bootloader"))
        assertFalse(ShellRepository.isDangerous("pm list packages -3"))
        assertFalse(ShellRepository.isDangerous("appops get com.example.app"))
    }

    @Test
    fun serverStatusIsRunningReflectsStatusString() {
        assertTrue(ServerStatus(status = "Running").isRunning)
        assertTrue(ServerStatus(status = "running").isRunning)
        assertFalse(ServerStatus(status = "Stopped").isRunning)
        assertFalse(ServerStatus(status = "Starting").isRunning)
    }
}
