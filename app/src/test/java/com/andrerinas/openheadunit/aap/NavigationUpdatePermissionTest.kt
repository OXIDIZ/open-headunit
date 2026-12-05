package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertFalse
import org.junit.Test
import java.io.File

class NavigationUpdatePermissionTest {

    @Test
    fun manifestLeavesNavigationBroadcastAccessibleToLocalWidgets() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        val manifest = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")
        val xml = manifest.readText()
        assertFalse(
            "The Geely manifest must leave navigation updates available to separately signed widgets",
            Regex("""android:name="[^"]+\.permission\.NAVIGATION_UPDATE"""").containsMatchIn(xml),
        )
    }
}
