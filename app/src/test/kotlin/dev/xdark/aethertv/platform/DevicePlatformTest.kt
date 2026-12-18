package dev.xdark.aethertv.platform

import org.junit.Assert.assertEquals
import org.junit.Test

class DevicePlatformTest {

    @Test
    fun detectsViddaByHisensePackages() {
        val platform = DevicePlatform.detect(
            manufacturer = "Hisense",
            brand = "Hisense",
            model = "VIDAA_TV",
            device = "MT9653",
            product = "VIDAA_TV",
            installedPackages = setOf("com.jamdeo.tv.service", "com.hisense.tv.baseservice"),
        )
        assertEquals(ProjectorPlatform.VIDDA, platform)
    }

    @Test
    fun detectsJmgoBySystemPackages() {
        val platform = DevicePlatform.detect(
            manufacturer = "JMGO",
            brand = "JMGO",
            model = "KD11CN",
            device = "KD11CN",
            product = "KD11CN_an64_cd",
            installedPackages = setOf("com.jmgo.launcher", "com.jmgo.hippo"),
        )
        assertEquals(ProjectorPlatform.JMGO, platform)
    }

    @Test
    fun detectsJmgoByBuildModelFallback() {
        val platform = DevicePlatform.detect(
            manufacturer = "Holatek",
            brand = "JMGO",
            model = "KD11CN",
            device = "KD11CN",
            product = "KD11CN_an64_cd",
            installedPackages = emptySet(),
        )
        assertEquals(ProjectorPlatform.JMGO, platform)
    }

    @Test
    fun detectsGenericAndroidTvWhenNeitherMatches() {
        val platform = DevicePlatform.detect(
            manufacturer = "Google",
            brand = "google",
            model = "Chromecast",
            device = "sabrina",
            product = "sabrina",
            installedPackages = emptySet(),
        )
        assertEquals(ProjectorPlatform.GENERIC, platform)
    }
}
