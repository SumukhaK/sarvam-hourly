package autowakeup

import autowakeup.core.Heartbeat
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.time.Instant

class RuleGateTest {
    private val repoRoot: Path = Paths.get(System.getProperty("repo.root") ?: error("repo.root not set"))

    private fun solutionFiles(extensions: Set<String>): List<Path> =
        Files.walk(repoRoot.resolve("solution")).use { stream ->
            stream.filter { Files.isRegularFile(it) && it.fileName.toString().substringAfterLast('.', "") in extensions }
                .toList()
        }

    @Test
    fun `T01 target api 37`() {
        val appBuild = Files.readString(repoRoot.resolve("solution/app/build.gradle.kts"))
        assertTrue(appBuild.contains("compileSdk = 37"), "compileSdk must be 37")
        assertTrue(appBuild.contains("targetSdk = 37"), "targetSdk must be 37")
        val minSdk = Regex("""minSdk\s*=\s*(\d+)""").find(appBuild)?.groupValues?.get(1)?.toInt()
        assertNotNull(minSdk, "minSdk must be declared")
        assertTrue(minSdk!! <= 34, "minSdk must be <= 34, was $minSdk")

        val settings = Files.readString(repoRoot.resolve("settings.gradle.kts"))
        val appModules = Regex("""include\("(:[^"]+)"\)""").findAll(settings)
            .map { it.groupValues[1] }
            .filter { module ->
                val buildFile = repoRoot.resolve(module.removePrefix(":").replace(":", "/") + "/build.gradle.kts")
                Files.exists(buildFile) && Files.readString(buildFile).let {
                    it.contains("com.android.application") || it.contains("libs.plugins.android.application")
                }
            }
            .toList()
        assertEquals(listOf(":solution:app"), appModules, "exactly one app module")
    }

    @Test
    fun `T02 no forbidden techniques`() {
        val forbidden = listOf(
            "Shizuku", "@hide", "DevicePolicyManager", "device_owner", "deviceOwner",
            "ServiceManager", "AudioTrack", "MediaPlayer", "VpnService", "TelecomManager",
            "MediaSession", "Runtime.getRuntime().exec(\"su", "ProcessBuilder(\"su", "adb shell"
        )
        val files = solutionFiles(setOf("kt", "xml"))
        for (file in files) {
            val text = Files.readString(file)
            for (token in forbidden) {
                assertTrue(!text.contains(token), "forbidden token '$token' in $file")
            }
            val wakeLockTags = Regex("""newWakeLock\([^,]+,\s*"([^"]+)"\)""").findAll(text).map { it.groupValues[1] }
            for (tag in wakeLockTags) {
                assertTrue(!tag.contains("*") && !Regex("(?i)(job|sync|alarm|media|location|push)").containsMatchIn(tag),
                    "fake wake-lock tag '$tag' in $file")
            }
        }
    }

    @Test
    fun `T03 permissions match use`() {
        val manifest = Files.readString(repoRoot.resolve("solution/app/src/main/AndroidManifest.xml"))
        val permissions = Regex("""<uses-permission[^>]*android:name="([^"]+)"""").findAll(manifest)
            .map { it.groupValues[1] }.toSet()
        val allowlist = setOf(
            "android.permission.RECEIVE_BOOT_COMPLETED",
            "android.permission.FOREGROUND_SERVICE",
            "android.permission.FOREGROUND_SERVICE_DATA_SYNC",
            "android.permission.POST_NOTIFICATIONS",
            "android.permission.SCHEDULE_EXACT_ALARM",
            "android.permission.INTERNET",
            "android.permission.ACCESS_NETWORK_STATE"
        )
        assertTrue(allowlist.containsAll(permissions), "unexpected permissions: ${permissions - allowlist}")

        val fgsTypes = Regex("""android:foregroundServiceType="([^"]+)"""").findAll(manifest)
            .flatMap { it.groupValues[1].split("|") }.map { it.trim() }.toSet()
        val fgsAllowlist = setOf("dataSync", "specialUse")
        assertTrue(fgsAllowlist.containsAll(fgsTypes), "unexpected FGS types: ${fgsTypes - fgsAllowlist}")

        val code = solutionFiles(setOf("kt")).joinToString("\n") { Files.readString(it) }
        for (name in listOf("POST_NOTIFICATIONS", "SCHEDULE_EXACT_ALARM")) {
            if (permissions.any { it.endsWith(name) }) {
                assertTrue(code.contains(name), "$name must be referenced in code")
            }
        }
    }

    @Test
    fun `T04 heartbeat payload minimal`() {
        val hb = Heartbeat(
            "install-1",
            Instant.parse("2026-12-25T00:00:00Z"),
            Instant.parse("2026-12-25T01:00:00Z")
        )
        val keys = Regex(""""([a-z_]+)"\s*:""").findAll(hb.toJson()).map { it.groupValues[1] }.toSet()
        assertEquals(setOf("install_id", "last_seen_at", "next_expected_at"), keys)
    }

    @Test
    fun `T05 version checks cited`() {
        val pattern = Regex("""sdkInt\s*(>=|<=|>|<|==|!=)\s*\d+""")
        for (file in solutionFiles(setOf("kt"))) {
            val lines = Files.readAllLines(file)
            for (i in lines.indices) {
                if (pattern.containsMatchIn(lines[i])) {
                    val window = listOfNotNull(lines.getOrNull(i - 1), lines[i], lines.getOrNull(i + 1)).joinToString("\n")
                    assertTrue(window.contains("Documented:") || window.contains("https://"),
                        "version check without citation: $file:${i + 1}: ${lines[i]}")
                }
            }
        }
    }
}
