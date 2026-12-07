package com.manikant.valo.lint

import com.android.resources.ResourceFolderType
import com.android.tools.lint.client.api.UElementHandler
import com.android.tools.lint.detector.api.Category
import com.android.tools.lint.detector.api.Context
import com.android.tools.lint.detector.api.Detector
import com.android.tools.lint.detector.api.Implementation
import com.android.tools.lint.detector.api.Issue
import com.android.tools.lint.detector.api.JavaContext
import com.android.tools.lint.detector.api.Scope
import com.android.tools.lint.detector.api.Severity
import com.android.tools.lint.detector.api.SourceCodeScanner
import com.android.tools.lint.detector.api.XmlContext
import com.android.tools.lint.detector.api.XmlScanner
import com.android.tools.lint.detector.api.XmlScannerConstants
import org.jetbrains.uast.UCallExpression
import org.jetbrains.uast.UElement
import org.jetbrains.uast.ULiteralExpression
import org.w3c.dom.Attr
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.util.EnumSet

/**
 * Fails on hard-coded colours outside `:core:designsystem` (APP_SPEC §10): `Color(0x…)` calls,
 * hex colour strings such as `"#B87333"` in Kotlin or Java, and hex colours in resource XML.
 * Features read semantic roles from `ValoTheme.colors` instead; raw values live in `ValoPalette`.
 *
 * The design system module is recognised by its namespace, so the check behaves the same whether
 * lint runs per module or from `:app` with `checkDependencies`.
 */
class HardcodedColorDetector :
    Detector(),
    SourceCodeScanner,
    XmlScanner {

    override fun getApplicableUastTypes(): List<Class<out UElement>> =
        listOf(UCallExpression::class.java, ULiteralExpression::class.java)

    override fun createUastHandler(context: JavaContext): UElementHandler? {
        if (isDesignSystem(context)) return null
        return object : UElementHandler() {
            override fun visitCallExpression(node: UCallExpression) {
                // The identifier as written, so it works whether `Color` resolves to Compose's
                // factory function, a constructor, or nothing at all.
                val name = node.methodIdentifier?.name ?: node.methodName
                if (name != "Color") return
                val hexArgument = node.valueArguments.firstOrNull { it.isHexIntegerLiteral() } ?: return
                context.report(
                    ISSUE,
                    node,
                    context.getLocation(node),
                    "Hard-coded colour `${hexArgument.sourcePsi?.text}`: use a `ValoTheme.colors` role. " +
                        "Raw colours belong in `:core:designsystem`.",
                )
            }

            override fun visitLiteralExpression(node: ULiteralExpression) {
                val value = node.value as? String ?: return
                if (!SOURCE_HEX_COLOR.matches(value)) return
                context.report(ISSUE, node, context.getLocation(node), message(value))
            }
        }
    }

    override fun appliesTo(folderType: ResourceFolderType): Boolean = true

    override fun getApplicableElements(): Collection<String> = XmlScannerConstants.ALL

    override fun getApplicableAttributes(): Collection<String> = XmlScannerConstants.ALL

    override fun visitElement(context: XmlContext, element: Element) {
        if (isDesignSystem(context)) return
        val children = element.childNodes
        for (i in 0 until children.length) {
            val child = children.item(i)
            val text = child.nodeValue?.trim()
            if (child.nodeType == Node.TEXT_NODE && text != null && XML_HEX_COLOR.matches(text)) {
                context.report(ISSUE, child, context.getLocation(child), message(text))
            }
        }
    }

    override fun visitAttribute(context: XmlContext, attribute: Attr) {
        if (isDesignSystem(context)) return
        val value = attribute.value.trim()
        if (XML_HEX_COLOR.matches(value)) {
            context.report(ISSUE, attribute, context.getValueLocation(attribute), message(value))
        }
    }

    private fun UElement.isHexIntegerLiteral(): Boolean =
        this is ULiteralExpression && sourcePsi?.text?.startsWith("0x", ignoreCase = true) == true

    private fun isDesignSystem(context: Context): Boolean {
        val namespace = context.project.getPackage() ?: return false
        return namespace == DESIGN_SYSTEM_NAMESPACE || namespace.startsWith("$DESIGN_SYSTEM_NAMESPACE.")
    }

    private fun message(color: String) =
        "Hard-coded colour `$color`: use a `ValoTheme.colors` role or a `@color` resource from " +
            "`:core:designsystem`. Raw colours belong in the design system."

    companion object {
        private const val DESIGN_SYSTEM_NAMESPACE = "com.manikant.valo.core.designsystem"

        /** `Color.parseColor` formats: #RRGGBB and #AARRGGBB. Shorter strings are too often not colours. */
        private val SOURCE_HEX_COLOR = Regex("^#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

        /** Android resource colour formats: #RGB, #ARGB, #RRGGBB and #AARRGGBB. */
        private val XML_HEX_COLOR = Regex("^#([0-9a-fA-F]{3,4}|[0-9a-fA-F]{6}|[0-9a-fA-F]{8})$")

        @JvmField
        val ISSUE: Issue = Issue.create(
            id = "ValoHardcodedColor",
            briefDescription = "Hard-coded colour outside the design system",
            explanation = """
                Colours come from the design system so that both themes, contrast checks and later \
                palette changes apply everywhere. Use a semantic role from `ValoTheme.colors` in \
                Compose, or a `@color` resource defined in `:core:designsystem` in XML. Only \
                `:core:designsystem` may hold `Color(0x…)` values or hex colour strings.
                """,
            category = Category.CORRECTNESS,
            priority = 6,
            severity = Severity.ERROR,
            implementation = Implementation(
                HardcodedColorDetector::class.java,
                EnumSet.of(Scope.JAVA_FILE, Scope.RESOURCE_FILE),
                Scope.JAVA_FILE_SCOPE,
                Scope.RESOURCE_FILE_SCOPE,
            ),
        )
    }
}
