package com.music.bitchord

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReChordLogoAspectTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        while (dir != null) {
            if (File(dir, "settings.gradle.kts").isFile) return dir
            dir = dir.parentFile
        }
        error("Could not locate ReChord repo root")
    }

    @Test
    fun noSourceFileUsesLegacyWideLogoAspectRatio() {
        val root = repoRoot()
        val scanRoots = listOf("app/src/main", "sharedUi/src", "tv/src/main", "wearos/src/main")
            .map { File(root, it) }
            .filter { it.isDirectory }
        val offenders = mutableListOf<String>()
        for (scanRoot in scanRoots) {
            scanRoot.walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    val text = file.readText()
                    if (text.contains("730f / 484f") || text.contains("730f/484f")) {
                        offenders += file.relativeTo(root).path
                    }
                }
        }
        assertTrue(
            "Legacy 730:484 non-square ic_logo aspect ratio found in: $offenders",
            offenders.isEmpty(),
        )
    }

    @Test
    fun replayPosterAndStoryMarksDoNotHardcodeWideLogoSize() {
        val root = repoRoot()
        val poster = File(root, "app/src/main/java/com/music/bitchord/ui/replay/ReplayPoster.kt").readText()
        assertFalse(
            "ReplayPoster must not hardcode LOGO_W = 66f for 1:1 ic_logo",
            poster.contains("LOGO_W = 66f"),
        )
        assertTrue(
            "ReplayPoster drawLogo must derive width from intrinsic aspect ratio",
            poster.contains("intrinsicWidth") && poster.contains("intrinsicHeight"),
        )
        val stories = File(root, "app/src/main/java/com/music/bitchord/ui/replay/ReplayStories.kt").readText()
        val yearStories = File(root, "app/src/main/java/com/music/bitchord/ui/replay/year/ReplayYearStories.kt").readText()
        val card = File(root, "sharedUi/src/jvmSharedMain/kotlin/com/music/bitchord/ui/replay/ReplayCard.kt").readText()
        val onboarding = File(root, "app/src/main/java/com/music/bitchord/ui/onboarding/OnboardingScreen.kt").readText()

        assertFalse(stories.contains("size(width = 26.dp, height = 17.dp)"))
        assertFalse(yearStories.contains("size(width = 26.dp, height = 17.dp)"))
        assertFalse(card.contains("size(width = 34.dp, height = 22.dp)"))
        assertFalse(onboarding.contains("size(width = 46.dp, height = 30.dp)"))
    }

    @Test
    fun logoAndNotificationViewportsAreTightlyCroppedSquare() {
        val root = repoRoot()
        val logoFiles = listOf(
            "app/src/main/res/drawable/ic_logo.xml",
            "sharedUi/src/commonMain/composeResources/drawable/ic_logo.xml",
            "wearos/src/main/res/drawable/ic_logo.xml",
        )
        for (path in logoFiles) {
            val content = File(root, path).readText()
            assertTrue("$path must use tight 164x164 viewport", content.contains("android:viewportWidth=\"164\"") && content.contains("android:viewportHeight=\"164\""))
        }
        val notificationFiles = listOf(
            "app/src/main/res/drawable/ic_notification_logo.xml",
            "wearos/src/main/res/drawable/ic_notification.xml",
        )
        for (path in notificationFiles) {
            val content = File(root, path).readText()
            assertTrue("$path must use tight 180x180 viewport", content.contains("android:viewportWidth=\"180\"") && content.contains("android:viewportHeight=\"180\""))
        }
    }
}
