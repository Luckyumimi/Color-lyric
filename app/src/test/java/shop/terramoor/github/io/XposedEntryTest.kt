package shop.terramoor.github.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class XposedEntryTest {
    private fun resource(name: String): String {
        val url = javaClass.classLoader?.getResource("META-INF/xposed/$name")
        assertNotNull(name, url)
        return url!!.readText()
    }

    // LSPosed only hot reloads a module with exactly one Java entry class.
    @Test fun singleJavaEntryHostsTheParts() {
        val entries = resource("java_init.list").lines().map(String::trim).filter(String::isNotEmpty)
        // By name: loading the class would need the Xposed API, which is compile-only.
        assertEquals(listOf("shop.terramoor.github.io.ColorLyricModule"), entries)
    }

    @Test fun updatesHotReloadAutomatically() {
        assertTrue(resource("module.prop").lines().any { it.trim() == "autoHotReload=true" })
    }
}
