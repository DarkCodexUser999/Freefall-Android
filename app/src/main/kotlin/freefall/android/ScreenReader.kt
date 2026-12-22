package freefall.android

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import freefall.core.Element

/** The controls on screen, in screen pixels, with the live node behind each one. */
class ScreenTree(
    val app: String,
    val packageName: String,
    val elements: List<Element>,
    val nodes: Map<Int, AccessibilityNodeInfo>,
    val dialogText: String?,
    val keyboard: Boolean,
) {
    /** Changes when anything the user could see in the tree changes. */
    val signature = elements.hashCode()

    fun sameAs(other: ScreenTree) = signature == other.signature && packageName == other.packageName
}

class ScreenReader(private val service: AccessibilityService) {
    fun read(screen: Rect): ScreenTree {
        val elements = mutableListOf<Element>()
        val nodes = mutableMapOf<Int, AccessibilityNodeInfo>()
        val covered = mutableListOf<Rect>()
        var front: AccessibilityNodeInfo? = null
        var dialog: String? = null
        var title = ""
        var keyboard = false

        // Front to back. A control hidden behind a window in front of it is left out.
        for (window in service.windows.sortedByDescending { it.layer }) {
            if (window.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
            val bounds = Rect().also(window::getBoundsInScreen)
            val behind = covered.toList()
            if (window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD) {
                covered += bounds
                keyboard = true
                continue
            }
            // The status and navigation bars.
            if (window.type == AccessibilityWindowInfo.TYPE_SYSTEM && bounds.height() < screen.height() / 4) continue
            val root = window.root ?: continue
            if (front == null || window.isActive) {
                front = root
                title = window.title?.toString().orEmpty()
            }
            if (dialog == null && bounds.height() < screen.height() * 9 / 10) dialog = texts(root, 40).joinToString(" ")
            walk(root, 0) { node ->
                if (elements.size >= MAX_ELEMENTS) return@walk
                val box = Rect().also(node::getBoundsInScreen)
                if (!box.intersect(screen) || behind.any { it.contains(box.centerX(), box.centerY()) }) return@walk
                element(node, box, elements.size + 1)?.let {
                    elements += it
                    nodes[it.id] = node
                }
            }
            covered += bounds
        }
        val packageName = front?.packageName?.toString().orEmpty()
        return ScreenTree(appName(packageName, title), packageName, elements, nodes, dialog, keyboard)
    }

    private fun walk(node: AccessibilityNodeInfo, depth: Int, visit: (AccessibilityNodeInfo) -> Unit) {
        if (depth > MAX_DEPTH || !node.isVisibleToUser) return
        visit(node)
        for (i in 0 until node.childCount) node.getChild(i)?.let { walk(it, depth + 1, visit) }
    }

    private fun element(node: AccessibilityNodeInfo, box: Rect, id: Int): Element? {
        val acts = node.isClickable || node.isLongClickable || node.isCheckable || node.isEditable
        val own = ownText(node)
        if (!acts && own.isBlank()) return null
        // Text inside a tappable row already names the row.
        if (!acts && tappableParent(node)) return null
        return Element(
            id = id,
            role = role(node),
            label = if (own.isBlank() && !node.isEditable) texts(node, 6).joinToString(", ") else own,
            left = box.left, top = box.top, right = box.right, bottom = box.bottom,
            editable = node.isEditable,
            password = node.isPassword,
            clickable = acts,
            search = isSearch(node),
            focused = node.isFocused,
            checked = if (node.isCheckable) node.isChecked else null,
        )
    }

    private fun tappableParent(node: AccessibilityNodeInfo): Boolean {
        var parent = node.parent
        repeat(4) {
            val p = parent ?: return false
            if (p.isClickable) return true
            parent = p.parent
        }
        return false
    }

    /** Never the contents of a password field, only its hint. */
    private fun ownText(node: AccessibilityNodeInfo): String {
        val hint = node.hintText?.toString().orEmpty()
        if (node.isPassword) return hint.ifBlank { "Password" }
        val text = node.text?.toString().orEmpty()
        val description = node.contentDescription?.toString().orEmpty()
        if (node.isEditable) {
            val name = description.ifBlank { hint }
            return if (text.isBlank() || node.isShowingHintText) name else "$name: $text".removePrefix(": ")
        }
        return if (description.isNotBlank() && !description.contains(text)) "$text $description".trim() else text.ifBlank { description }
    }

    private fun texts(node: AccessibilityNodeInfo, limit: Int): List<String> {
        val out = mutableListOf<String>()
        walk(node, 0) { if (out.size < limit) ownText(it).takeIf(String::isNotBlank)?.let(out::add) }
        return out.distinct()
    }

    /** Only a field that says so itself: pressing Enter anywhere else may send a message. */
    private fun isSearch(node: AccessibilityNodeInfo): Boolean {
        if (!node.isEditable) return false
        val name = listOf(node.hintText, node.contentDescription, node.viewIdResourceName?.substringAfter(":id/"))
        return name.any { it != null && SEARCH.containsMatchIn(it) }
    }

    private fun role(node: AccessibilityNodeInfo): String {
        val type = node.className?.toString().orEmpty().substringAfterLast('.')
        return when {
            node.isEditable -> "field"
            type.contains("Switch") || type.contains("Toggle") -> "switch"
            type.contains("CheckBox") -> "checkbox"
            type.contains("Radio") -> "radio"
            type.contains("Button") -> "button"
            type.contains("Tab") -> "tab"
            node.isClickable -> "item"
            type.contains("Image") -> "image"
            else -> "text"
        }
    }

    /** Android hides the names of apps without a launcher icon, so the window title stands in. */
    private fun appName(packageName: String, title: String): String = runCatching {
        val pm = service.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
    }.getOrDefault(title.ifBlank { packageName }.ifBlank { "the screen" })

    private companion object {
        const val MAX_ELEMENTS = 120
        const val MAX_DEPTH = 60
        val SEARCH = Regex("search|url_bar|address bar|web address", RegexOption.IGNORE_CASE)
    }
}
