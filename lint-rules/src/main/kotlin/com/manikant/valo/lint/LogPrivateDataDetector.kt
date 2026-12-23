package com.manikant.valo.lint

import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.intellij.psi.PsiClassType
import com.intellij.psi.PsiMethod
import com.intellij.psi.PsiType
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UExpression
import org.jetbrains.uast.ULiteralExpression
import org.jetbrains.uast.UParenthesizedExpression
import org.jetbrains.uast.UPolyadicExpression
import org.jetbrains.uast.UQualifiedReferenceExpression
import org.jetbrains.uast.USimpleNameReferenceExpression
import org.jetbrains.uast.UastBinaryOperator

/**
 * Flags log calls (`android.util.Log`, `println`/`print`, `printStackTrace`) that could put a
 * user's money data in Logcat (APP_SPEC §11: no amounts, merchants or message text in logs). A
 * message may name what failed and the exception's class, never data: an argument (or a piece of
 * a string template) is flagged when it is a `Money`, an exception (its message and stack trace
 * may quote input), or a value whose name says it holds an amount, a merchant, message text or
 * the like. Release builds strip logging with R8 as well (`strip-logs.keep`); this check keeps
 * debug-only and profileable builds clean and the intent visible in review.
 *
 * Code under `src/debug/` (developer screens) is not checked; lint skips tests by default.
 */
class LogPrivateDataDetector :
    Detector(),
    SourceCodeScanner {

    override fun getApplicableMethodNames(): List<String> = (LOG_METHODS + PRINT_METHODS + "printStackTrace").distinct()

    override fun visitMethodCall(context: JavaContext, node: UCallExpression, method: PsiMethod) {
        if (isDebugSource(context)) return
        val evaluator = context.evaluator
        val name = method.name
        val why = when {
            // Everything after the tag.
            name in LOG_METHODS && evaluator.isMemberInClass(method, "android.util.Log") ->
                node.valueArguments.drop(1).firstRisk()

            name in PRINT_METHODS && isConsolePrint(method) -> node.valueArguments.firstRisk()

            name == "printStackTrace" && evaluator.isMemberInSubClassOf(method, THROWABLE, false) ->
                "`printStackTrace()` writes the exception's message to Logcat"

            else -> null
        }
        if (why != null) report(context, node, why)
    }

    private fun List<UExpression>.firstRisk(): String? = flatMap(::pieces).firstNotNullOfOrNull(::risk)

    private fun isConsolePrint(method: PsiMethod): Boolean {
        val owner = method.containingClass?.qualifiedName
        return owner == "kotlin.io.ConsoleKt" || owner == "java.io.PrintStream"
    }

    /** A string template or concatenation in its pieces; any other expression as itself. */
    private fun pieces(expression: UExpression): List<UExpression> = when (expression) {
        is UParenthesizedExpression -> pieces(expression.expression)

        is UPolyadicExpression ->
            if (expression.operator ==
                UastBinaryOperator.PLUS
            ) {
                expression.operands.flatMap(::pieces)
            } else {
                listOf(expression)
            }

        else -> listOf(expression)
    }

    /** Why [piece] may hold user data, or `null`. */
    private fun risk(piece: UExpression): String? {
        if (piece is ULiteralExpression) return null
        val type = piece.getExpressionType()
        val name = when (piece) {
            is UQualifiedReferenceExpression -> (piece.selector as? USimpleNameReferenceExpression)?.identifier
                ?: (piece.selector as? UCallExpression)?.methodName

            is USimpleNameReferenceExpression -> piece.identifier

            is UCallExpression -> piece.methodName

            else -> null
        }
        return when {
            type.isA(
                THROWABLE,
            ) -> "an exception's message and stack trace may quote user data; log `e.javaClass.simpleName`"

            type.isA(MONEY) -> "logs an amount"

            name != null && riskyWord(name) != null -> "`$name` may hold ${riskyWord(name)}"

            else -> null
        }
    }

    private fun PsiType?.isA(qualifiedName: String): Boolean {
        val classType = this as? PsiClassType ?: return false
        return classType.canonicalText == qualifiedName || classType.superTypes.any { it.isA(qualifiedName) }
    }

    /** The first camel-case word of [name] that names user data, as written. */
    private fun riskyWord(name: String): String? = name.split(CAMEL_CASE).map { it.lowercase() }
        .firstOrNull { it in RISKY_WORDS }

    private fun isDebugSource(context: JavaContext): Boolean =
        context.file.invariantSeparatorsPath.contains("/src/debug/")

    private fun report(context: JavaContext, node: UCallExpression, why: String) {
        context.report(ISSUE, node, context.getLocation(node), "Log call may leak user data: $why.")
    }

    companion object {
        private val LOG_METHODS = listOf("v", "d", "i", "w", "e", "wtf", "println")
        private val PRINT_METHODS = listOf("println", "print")
        private const val THROWABLE = "java.lang.Throwable"
        private const val MONEY = "com.manikant.valo.core.common.money.Money"
        private val CAMEL_CASE = Regex("(?<=[a-z0-9])(?=[A-Z])|_")

        /** Words in a value's name that say it holds a user's money data or their messages. */
        private val RISKY_WORDS = setOf(
            "amount", "amounts", "money", "minor", "balance", "balances", "merchant", "merchants", "payee",
            "body", "text", "message", "messages", "sms", "narration", "note", "notes", "description",
            "sender", "account", "accounts", "card", "vpa", "upi", "transaction", "transactions", "txn",
            "prompt", "question", "answer", "reply", "query", "input", "content", "raw",
        )

        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "ValoLogPrivateData",
            briefDescription = "Log call that may contain user data",
            explanation = """
                Valo's logs must never hold amounts, merchants or message text (APP_SPEC §11). Log \
                what failed and the exception's class (`e.javaClass.simpleName`), not values, \
                exception messages or stack traces. Release builds strip logging with R8 too, but \
                debug and profileable builds keep it, and bug reports carry Logcat.
                """,
            category = Category.SECURITY,
            priority = 8,
            severity = Severity.ERROR,
            implementation = Implementation(LogPrivateDataDetector::class.java, Scope.JAVA_FILE_SCOPE),
        )
    }
}
