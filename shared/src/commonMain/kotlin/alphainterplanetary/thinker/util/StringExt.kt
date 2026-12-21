package alphainterplanetary.thinker.util

private val horizontalWhitespaceRegex = Regex("[\\s&&[^\\r\\n]]+")
private val multipleNewlinesRegex = Regex("\\n{3,}")
private val allWhitespaceRegex = Regex("\\s+")

/** Collapses all whitespace runs to a single space and trims the ends. */
fun String.normalizeWhitespace(): String =
  replace(allWhitespaceRegex, " ").trim()

/**
 * Collapses horizontal whitespace to single spaces while preserving line breaks.
 * Runs of three or more newlines are collapsed to a single blank line.
 */
fun String.normalizeInlineWhitespace(): String =
  replace(horizontalWhitespaceRegex, " ")
    .lines()
    .joinToString("\n") { it.trim() }
    .replace(multipleNewlinesRegex, "\n\n").trim()

/** The first JSON array contained in this string, if any (ignoring fences and prose). */
fun String.jsonArray(): String? {
  val start = indexOf('[')
  if (start == -1) return null

  var depth = 0
  var inString = false
  var isEscaped = false

  for (i in start until length) {
    val char = this[i]

    if (inString) {
      when {
        isEscaped -> {
          isEscaped = false
        }

        char == '\\' -> {
          isEscaped = true
        }

        char == '"' -> {
          inString = false
        }
      }
      continue
    }

    when (char) {
      // Brackets inside a JSON string are content, not structure, so a question
      // like "What about [draft]?" doesn't truncate the array at its first `]`.
      '"' -> inString = true
      '[' -> depth++
      ']' -> {
        depth--
        if (depth == 0) {
          return substring(start, i + 1)
        }
      }
    }
  }

  return null
}
