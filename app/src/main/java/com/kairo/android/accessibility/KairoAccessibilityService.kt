package com.kairo.android.accessibility

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.kairo.android.control.routines.RoutineAppTrigger

/**
 * Reads only what is present in the real accessibility tree. Nodes are never
 * invented, and editable fields never contribute their typed contents.
 */
class KairoAccessibilityService : AccessibilityService() {
    @Volatile
    private var latest: ScreenSnapshot? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        captureCurrentWindow()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_FOCUSED,
            AccessibilityEvent.TYPE_VIEW_SCROLLED,
            AccessibilityEvent.TYPE_WINDOWS_CHANGED -> captureCurrentWindow()
        }
    }

    override fun onInterrupt() {
        // No spoken feedback is owned by the service.
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    fun snapshot(): ScreenSnapshot? = latest

    fun performGlobalActionSafe(action: Int): Boolean {
        return try {
            performGlobalAction(action)
        } catch (e: Exception) {
            false
        }
    }

    private fun captureCurrentWindow() {
        try {
            val root = rootInActiveWindow ?: return
            val pkg = root.packageName?.toString().orEmpty()
            if (pkg.isEmpty()) return
            if (pkg == packageName) {
                latest = ScreenSnapshot(
                    packageName = pkg,
                    appLabel = "KAIRO",
                    title = "",
                    elements = emptyList(),
                    capturedAt = System.currentTimeMillis()
                )
                return
            }
            // Authorized routines triggered by opening a specific app.
            RoutineAppTrigger.onAppOpened(applicationContext, pkg)
            val appLabel = try {
                val info = packageManager.getApplicationInfo(pkg, 0)
                packageManager.getApplicationLabel(info).toString()
            } catch (e: Exception) {
                pkg
            }
            val rawTitle = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                root.paneTitle?.toString()
            } else {
                null
            }
            val elements = collectElements(root)
            latest = ScreenSnapshot(
                packageName = pkg,
                appLabel = SensitiveTextFilter.clean(appLabel, 80) ?: pkg,
                title = SensitiveTextFilter.clean(rawTitle, 80) ?: "",
                elements = elements,
                capturedAt = System.currentTimeMillis()
            )
        } catch (e: Exception) {
            // Keep the last valid snapshot. Never fabricate a screen.
        }
    }

    private data class PendingNode(
        val node: AccessibilityNodeInfo,
        val depth: Int,
        val clickableAncestor: Boolean
    )

    private fun collectElements(root: AccessibilityNodeInfo): List<ScreenElement> {
        val result = ArrayList<ScreenElement>()
        val stack = ArrayDeque<PendingNode>()
        stack.add(PendingNode(root, 0, false))
        var visited = 0
        var lastLabel = ""
        while (stack.isNotEmpty() && visited < MAX_NODES && result.size < MAX_ELEMENTS) {
            val item = stack.removeLast()
            visited++
            val node = item.node
            val className = node.className?.toString().orEmpty()
            val editable = node.isEditable || className.endsWith("EditText")
            val classNameButton = className.contains("Button", ignoreCase = true)
            val clickable = node.isClickable || classNameButton || item.clickableAncestor
            val checkable = node.isCheckable

            val description = SensitiveTextFilter.clean(
                node.contentDescription?.toString(),
                100
            )
            val hint = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                SensitiveTextFilter.clean(node.hintText?.toString(), 100)
            } else {
                null
            }
            val rawText = if (node.isPassword || editable) {
                null
            } else {
                SensitiveTextFilter.clean(node.text?.toString(), 160)
            }

            val label = when {
                node.isPassword -> description ?: hint ?: "campo protegido"
                editable -> description ?: hint ?: "campo de texto"
                clickable -> description ?: rawText
                else -> description ?: rawText
            }
            val kind = when {
                editable || node.isPassword -> "campo"
                clickable || classnameHasAny(className, "Button", "ImageButton", "Tab") -> "botao"
                checkable -> "opcao"
                else -> "texto"
            }

            if (!label.isNullOrBlank() && !SensitiveTextFilter.isSensitive(label)) {
                if (label != lastLabel || kind != "texto") {
                    val bounds = Rect().also { node.getBoundsInScreen(it) }
                    result.add(
                        ScreenElement(
                            kind = kind,
                            label = label,
                            clickable = clickable,
                            editable = editable,
                            bounds = "[${bounds.left},${bounds.top}][${bounds.right},${bounds.bottom}]"
                        )
                    )
                    lastLabel = label
                }
            }

            val childClickable = clickable || item.clickableAncestor
            for (i in node.childCount - 1 downTo 0) {
                val child = try {
                    node.getChild(i)
                } catch (e: Exception) {
                    null
                }
                if (child != null) {
                    stack.add(PendingNode(child, item.depth + 1, childClickable))
                }
            }
        }
        return result
    }

    private fun classnameHasAny(className: String, vararg parts: String): Boolean =
        parts.any { className.contains(it, ignoreCase = true) }

    companion object {
        private const val MAX_NODES = 180
        private const val MAX_ELEMENTS = 80

        @Volatile
        var instance: KairoAccessibilityService? = null

        fun isEnabled(context: Context): Boolean {
            val expected = ComponentName(context, KairoAccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { entry ->
                ComponentName.unflattenFromString(entry) == expected
            }
        }
    }
}

