package com.andrerinas.openheadunit.aap

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class NavigationUpdatePermissionTest {

    @Test
    fun manifestDeclaresExactBroadcastPermissionString() {
        val candidates = listOf(
            File("src/main/AndroidManifest.xml"),
            File("app/src/main/AndroidManifest.xml"),
        )
        val manifest = candidates.firstOrNull { it.isFile }
            ?: error("Could not locate AndroidManifest.xml from ${File(".").absolutePath}")
        val xml = manifest.readText()
        assertTrue(
            "AndroidManifest.xml must declare the navigation permission under the application ID",
            Regex("""<permission\s+android:name="\$\{applicationId}\.permission\.NAVIGATION_UPDATE"\s+android:protectionLevel="signature"""").containsMatchIn(xml),
        )
    }
}
