package shop.terramoor.github.io

import org.junit.Assert.assertEquals
import org.junit.Test
import shop.terramoor.github.io.settings.colorOsMajorVersion

class ColorOsVersionTest {
    @Test fun recognizesColorOs15WithoutConfusingItWithNewerRomVersionsOrBuildIds() {
        val cases = mapOf(
            "V15.0.0" to 15,
            " ColorOS 15.0 " to 15,
            "16.0.1" to 16,
            "V17.0.0" to 17,
            "CPH2653_15.0.0.123" to null,
            "V150.0" to null,
            "V1.0.0" to null,
        )
        cases.forEach { (version, expected) -> assertEquals(version, expected, colorOsMajorVersion(version)) }
    }
}
