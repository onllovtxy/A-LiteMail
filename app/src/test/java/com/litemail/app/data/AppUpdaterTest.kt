package com.litemail.app.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun comparesSemanticVersions() {
        assertTrue(AppUpdater.isNewerVersion("0.1.18", "0.1.17"))
        assertTrue(AppUpdater.isNewerVersion("v0.2.0", "0.1.17"))
        assertTrue(AppUpdater.isNewerVersion("1.0", "0.9.9"))
        assertTrue(AppUpdater.isNewerVersion("0.1.17.1", "0.1.17"))
        assertFalse(AppUpdater.isNewerVersion("0.1.17", "0.1.17"))
        assertFalse(AppUpdater.isNewerVersion("0.1.16", "0.1.17"))
        assertFalse(AppUpdater.isNewerVersion("0.1", "0.1.0"))
    }
}
