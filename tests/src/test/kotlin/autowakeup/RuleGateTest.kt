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

    private fun sourceFiles(extensions: Set<String>): List<Path> =
        listOf("solution", "sample").flatMap { dir ->
            val root = repoRoot.resolve(dir)
            if (!Files.exists(root)) {
                emptyList()
            } else {
                Files.walk(root).use { stream ->
                    stream.filter { Files.isRegularFile(it) && it.fileName.toString().substringAfterLast('.', "") in extensions }
                        .toList()
                }
            }
        }

    @Test
    fun `T01 target api 37`() {
        val sdkBuild = Files.readString(repoRoot.resolve("solution/sdk/build.gradle.kts"))
        assertTrue(sdkBuild.contains("compileSdk = 37"), "library compileSdk must be 37")
        val sdkMinSdk = Regex("""minSdk\s*=\s*(\d+)""").find(sdkBuild)?.groupValues?.get(1)?.toInt()
        assertNotNull(sdkMinSdk, "library minSdk must be declared")
        assertTrue(sdkMinSdk!! <= 34, "library minSdk must be <= 34, was $sdkMinSdk")

        val sampleBuild = Files.readString(repoRoot.resolve("sample/build.gradle.kts"))
        assertTrue(sampleBuild.contains("compileSdk = 37"), "sample compileSdk must be 37")
        assertTrue(sampleBuild.contains("targetSdk = 37"), "sample targetSdk must be 37")
        val sampleMinSdk = Regex("""minSdk\s*=\s*(\d+)""").find(sampleBuild)?.groupValues?.get(1)?.toInt()
        assertNotNull(sampleMinSdk, "sample minSdk must be declared")
        assertTrue(sampleMinSdk!! <= 34, "sample minSdk must be <= 34, was $sampleMinSdk")

        val settings = Files.readString(repoRoot.resolve("settings.gradle.kts"))
        val modules = Regex("""include\("(:[^"]+)"\)""").findAll(settings)
            .map { it.groupValues[1] }
            .toList()
        assertTrue(
            modules.containsAll(listOf(":solution:core", ":solution:sdk", ":sample", ":tests")),
            "settings must include core, sdk, sample, and tests: $modules"
        )

        val appModules = modules.filter { module ->
            val buildFile = repoRoot.resolve(module.removePrefix(":").replace(":", "/") + "/build.gradle.kts")
            Files.exists(buildFile) && Files.readString(buildFile).let {
                it.contains("com.android.application") || it.contains("libs.plugins.android.application")
            }
        }
        assertEquals(listOf(":sample"), appModules, "exactly one app module (the sample)")

        val libraryModules = modules.filter { module ->
            val buildFile = repoRoot.resolve(module.removePrefix(":").replace(":", "/") + "/build.gradle.kts")
            Files.exists(buildFile) && Files.readString(buildFile).let {
                it.contains("com.android.library") || it.contains("libs.plugins.android.library")
            }
        }
        assertEquals(listOf(":solution:sdk"), libraryModules, "exactly one Android library module")
    }

    @Test
    fun `T02 no forbidden techniques`() {
        val forbidden = listOf(
            "Shizuku", "@hide", "DevicePolicyManager", "device_owner", "deviceOwner",
            "ServiceManager", "AudioTrack", "MediaPlayer", "VpnService", "TelecomManager",
            "MediaSession", "Runtime.getRuntime().exec(\"su", "ProcessBuilder(\"su", "adb shell"
        )
        val files = sourceFiles(setOf("kt", "xml"))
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
        val manifest = Files.readString(repoRoot.resolve("solution/sdk/src/main/AndroidManifest.xml"))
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

        assertTrue(!manifest.contains("<activity"), "library manifest must have zero UI activities")

        val code = sourceFiles(setOf("kt")).joinToString("\n") { Files.readString(it) }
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
        for (file in sourceFiles(setOf("kt"))) {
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
