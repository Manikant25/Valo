package com.manikant.valo.ai.assistant

/** Counts the model tokens a text takes. */
fun interface TokenCounter {
    fun count(text: String): Int
}

/**
 * A conservative estimate for when the real tokenizer isn't at hand (unit tests, the budget check
 * before a turn): one token per 3.2 ASCII characters, and one per other character (currency
 * symbols, Devanagari). Calibrated on the S1 tools prompt, which Gemma 4 E2B read as 1,247 tokens
 * with its chat template on the Fold4 (MODEL-EXPERIMENTS.md): this counts 1,285 for it, about 3%
 * more, so a prompt it passes fits. On device, `LlmSession.tokenCount()` gives the real number.
 */
object EstimatedTokenCounter : TokenCounter {
    // 3.2 characters per token, kept in integers: tokens = ceil(ascii × 10 / 32).
    private const val TENTHS = 10
    private const val TENTH_CHARS_PER_TOKEN = 32
    private const val ASCII_LIMIT = 0x80

    override fun count(text: String): Int {
        val ascii = text.count { it.code < ASCII_LIMIT }
        val other = text.length - ascii
        return (ascii * TENTHS + TENTH_CHARS_PER_TOKEN - 1) / TENTH_CHARS_PER_TOKEN + other
    }
}
