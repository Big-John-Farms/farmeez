package app.farmeez.model

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

// G14 proof: the shared rule modules stay free of Android. A rule that needs a Context, a
// Bitmap or any android.* type is not a pure rule — it belongs in the app, not in core-model
// or sync-core. This test walks both modules' main sources and fails on any "import android."
// line. (androidx.* is allowed and is not matched: "android." needs the dot, "androidx." has
// an x there.)
class NoAndroidImportsTest {

    private fun repoRoot(): File {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            if (File(dir, "core-model/src/main").isDirectory &&
                File(dir, "sync-core/src/main").isDirectory
            ) {
                return dir
            }
            dir = dir.parentFile
        }
        throw IllegalStateException(
            "repo root (core-model + sync-core) not found from ${System.getProperty("user.dir")}"
        )
    }

    @Test
    fun coreModelAndSyncCoreHaveNoAndroidImports() {
        val root = repoRoot()
        val offenders = mutableListOf<String>()
        for (module in listOf("core-model", "sync-core")) {
            File(root, "$module/src/main").walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .forEach { file ->
                    file.forEachLine { line ->
                        if (line.trimStart().startsWith("import android.")) {
                            offenders += "${file.path}: ${line.trim()}"
                        }
                    }
                }
        }
        assertTrue(
            "android.* imports in the shared modules (move the rule to the app):\n" +
                offenders.joinToString("\n"),
            offenders.isEmpty()
        )
    }
}
