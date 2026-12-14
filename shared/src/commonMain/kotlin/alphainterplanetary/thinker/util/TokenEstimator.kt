package alphainterplanetary.thinker.util

object TokenEstimator {
  /** Chars per token for the estimate, the usual ~4:1 rule of thumb. */
  private const val CHARS_PER_TOKEN: Int = 4

  /**
   * The estimated token cost of [text]. An estimate, not a count: the heuristic
   * is length, which is what the budget is protecting against and is close
   * enough to keep a prompt inside a model's window.
   */
  fun estimateTokens(text: String): Int = estimateTokens(text.length)

  fun estimateTokens(length: Int): Int = (length + CHARS_PER_TOKEN - 1) / CHARS_PER_TOKEN
}
