package autowakeup

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths

class SdkContractTest {
    private val repoRoot: Path = Paths.get(System.getProperty("repo.root") ?: error("repo.root not set"))

    @Test
    fun `T22 AutoWakeupManager public api`() {
        val file = repoRoot.resolve("solution/sdk/src/main/kotlin/autowakeup/android/AutoWakeupManager.kt")
        assertTrue(Files.exists(file), "AutoWakeupManager.kt must exist")
        val text = Files.readString(file)
        assertTrue(text.contains("package autowakeup.android"), "AutoWakeupManager must be in autowakeup.android")
        assertTrue(text.contains("class AutoWakeupManager"), "AutoWakeupManager class must be declared")
        for (method in listOf("fun initialize(", "fun checkIn(", "fun status(", "fun lastHeartbeat(")) {
            assertTrue(text.contains(method), "AutoWakeupManager must expose $method")
        }
        for (wrapped in listOf("DutyController", "HeartbeatStore", "AlarmScheduler")) {
            assertTrue(text.contains(wrapped), "AutoWakeupManager must wrap $wrapped")
        }
    }

    @Test
    fun `T23 library module builds aar`() {
        val sdkBuild = Files.readString(repoRoot.resolve("solution/sdk/build.gradle.kts"))
        assertTrue(
            sdkBuild.contains("com.android.library") || sdkBuild.contains("libs.plugins.android.library"),
            "solution/sdk must use the Android library plugin"
        )
        assertTrue(sdkBuild.contains("namespace = \"autowakeup.android\""), "library namespace must be autowakeup.android")
        assertTrue(sdkBuild.contains("compileSdk = 37"), "library compileSdk must be 37")

        val manifest = Files.readString(repoRoot.resolve("solution/sdk/src/main/AndroidManifest.xml"))
        assertFalse(manifest.contains("<activity"), "library manifest must not declare activities")

        val sampleBuild = Files.readString(repoRoot.resolve("sample/build.gradle.kts"))
        assertTrue(
            sampleBuild.contains("com.android.application") || sampleBuild.contains("libs.plugins.android.application"),
            "sample must use the Android application plugin"
        )
        assertTrue(sampleBuild.contains("project(\":solution:sdk\")"), "sample must depend on :solution:sdk")

        val settings = Files.readString(repoRoot.resolve("settings.gradle.kts"))
        for (module in listOf(":solution:core", ":solution:sdk", ":sample", ":tests")) {
            assertTrue(settings.contains("include(\"$module\")"), "settings must include $module")
        }
    }

    @Test
    fun `T24 CI workflow builds and uploads aar`() {
        val workflow = repoRoot.resolve(".github/workflows/sdk-ci.yml")
        assertTrue(Files.exists(workflow), "sdk-ci.yml must exist")
        val text = Files.readString(workflow)
        for (token in listOf(
            "ubuntu-latest",
            "actions/setup-java@v4",
            "android-actions/setup-android@v3",
            "./gradlew test",
            "./gradlew assembleRelease",
            "actions/upload-artifact",
            ".aar"
        )) {
            assertTrue(text.contains(token), "CI workflow must contain $token")
        }
    }

    @Test
    fun `T25 research scaffolding removed`() {
        val removed = listOf(
            "harness", "bench.sh", "program.md", "results.tsv", "HANDOFF.md",
            "eval.md", "decisions.md", "auto-wakeup-problem-statement.md"
        )
        for (path in removed) {
            assertFalse(Files.exists(repoRoot.resolve(path)), "$path must be removed from the sdk branch")
        }
    }
}
