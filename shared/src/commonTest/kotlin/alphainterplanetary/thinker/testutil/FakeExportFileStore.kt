package alphainterplanetary.thinker.testutil

import alphainterplanetary.thinker.export.ExportFileStore
import alphainterplanetary.thinker.export.ManagedExportFile

/** In-memory [ExportFileStore] for tests. */
class FakeExportFileStore : ExportFileStore {
  val files: MutableMap<String, ByteArray> = mutableMapOf()
  val lastModifiedByRef: MutableMap<String, Long> = mutableMapOf()

  override fun filenameFor(artifactId: String, extension: String): String =
    "$artifactId.$extension"

  override fun resolve(ref: String): String =
    if (ref.startsWith("mem://exports/")) ref else "mem://exports/$ref"

  override suspend fun listFiles(): List<ManagedExportFile> {
    return files.map { (key, bytes) ->
      val ref = key.removePrefix("mem://exports/")
      ManagedExportFile(
        ref = ref,
        name = ref,
        lastModifiedEpochMs = lastModifiedByRef[ref] ?: lastModifiedByRef[key],
        sizeBytes = bytes.size.toLong(),
      )
    }
  }

  override suspend fun writeBytes(ref: String, bytes: ByteArray): Result<Unit> = runCatching {
    files[resolve(ref)] = bytes
  }

  override suspend fun readBytes(ref: String): ByteArray? = files[resolve(ref)]

  override suspend fun delete(ref: String): Boolean {
    files.remove(resolve(ref))
    return true
  }
}
