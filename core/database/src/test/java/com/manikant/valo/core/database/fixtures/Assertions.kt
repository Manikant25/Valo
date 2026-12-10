package com.manikant.valo.core.database.fixtures

/** `assertThrows` for suspending code. */
suspend inline fun <reified T : Throwable> assertThrowsSuspending(block: suspend () -> Unit): T {
    val thrown = runCatching { block() }.exceptionOrNull()
    if (thrown is T) return thrown
    val actual = thrown?.let { it::class.simpleName } ?: "no exception"
    throw AssertionError("Expected ${T::class.simpleName}, got $actual")
}
