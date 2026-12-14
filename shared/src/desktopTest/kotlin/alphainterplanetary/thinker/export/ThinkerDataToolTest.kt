package alphainterplanetary.thinker.export

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ThinkerDataToolTest {
  @Test
  fun pythonToolReadsSharedInterchangeFixtures() {
    val root = findRepoRoot()
    val script = File(root, "tools/test_thinker_data.py")
    assertTrue(script.isFile, "Missing ${script.path}")

    val process = ProcessBuilder("python3", script.absolutePath)
      .directory(root)
      .redirectErrorStream(true)
      .start()
    val output = process.inputStream.bufferedReader().readText()
    val exit = process.waitFor()

    assertEquals(0, exit, "test_thinker_data.py failed:\n$output")
    assertTrue(output.contains("ok"), "Unexpected output:\n$output")
  }

  private fun findRepoRoot(): File {
    var dir = File(System.getProperty("user.dir")).absoluteFile
    repeat(8) {
      if (File(dir, "tools/test_thinker_data.py").isFile && File(
          dir,
          "settings.gradle.kts"
        ).isFile
      ) {
        return dir
      }
      dir = dir.parentFile ?: return dir
    }
    return File(System.getProperty("user.dir")).absoluteFile
  }
}
