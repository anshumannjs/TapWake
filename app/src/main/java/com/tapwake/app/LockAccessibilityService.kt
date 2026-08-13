package com.tapwake.app

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityEvent

class LockAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {

        super.onServiceConnected()

        instance = this

        Log.d(
            TAG,
            "Accessibility service connected"
        )
    }

    override fun onAccessibilityEvent(
        event: AccessibilityEvent?
    ) {

        Log.d(
            TAG,
            "Accessibility event: ${event?.eventType}"
        )
    }

    override fun onInterrupt() {
    }

    override fun onDestroy() {

        super.onDestroy()

        if (instance == this) {
            instance = null
        }
    }

    /**
     * Checks whether the current active accessibility window
     * belongs to Motorola Launcher.
     */
    fun isOnHomeScreen(): Boolean {

        val root = rootInActiveWindow
            ?: return false

        val packageName =
            root.packageName?.toString()
                ?: return false

        val result =
            packageName == "com.motorola.launcher3"

        Log.d(
            TAG,
            "Current package=$packageName home=$result"
        )

        return result
    }

    /**
     * Determines whether the supplied touchscreen coordinate
     * is empty space on the launcher.
     *
     * We walk the accessibility tree and look for visible
     * clickable/focusable nodes whose bounds contain the tap.
     *
     * If no such node contains the coordinate, we consider
     * it empty home-screen space.
     */
    fun isEmptyHomeSpace(
        x: Int,
        y: Int
    ): Boolean {

        val root = rootInActiveWindow
            ?: return false

        val packageName =
            root.packageName?.toString()
                ?: return false

        if (packageName != "com.motorola.launcher3") {
            return false
        }

        val result =
            !hasInteractiveNodeAt(
                root,
                x,
                y
            )

        Log.d(
            TAG,
            "Empty-space check x=$x y=$y result=$result"
        )

        return result
    }

    /**
     * Recursively searches the launcher accessibility tree.
     */
    private fun hasInteractiveNodeAt(
        node: AccessibilityNodeInfo,
        x: Int,
        y: Int
    ): Boolean {

        val bounds = Rect()

        node.getBoundsInScreen(bounds)

        if (
            bounds.contains(x, y) &&
            node.isVisibleToUser &&
            (
                node.isClickable ||
                node.isFocusable ||
                node.isLongClickable
            )
        ) {

            Log.d(
                TAG,
                "Interactive node hit: " +
                    "class=${node.className} " +
                    "text=${node.text} " +
                    "desc=${node.contentDescription} " +
                    "bounds=$bounds"
            )

            return true
        }

        for (
            i in 0 until node.childCount
        ) {

            val child = node.getChild(i)
                ?: continue

            try {

                if (
                    hasInteractiveNodeAt(
                        child,
                        x,
                        y
                    )
                ) {
                    return true
                }

            } finally {

                child.recycle()
            }
        }

        return false
    }

    fun lockScreen(): Boolean {

        val result =
            performGlobalAction(
                GLOBAL_ACTION_LOCK_SCREEN
            )

        Log.d(
            TAG,
            "GLOBAL_ACTION_LOCK_SCREEN result=$result"
        )

        return result
    }

    companion object {

        var instance:
            LockAccessibilityService? = null

        const val TAG = "TapWakeGesture"
    }

    fun isLauncherEmptySpace(x: Int, y: Int): Boolean {

    val root = rootInActiveWindow
        ?: return false

    val packageName =
        root.packageName?.toString()

    if (packageName != "com.motorola.launcher3") {
        return false
    }

    /*
     * Find an accessibility node whose bounds
     * contain the physical touch coordinate.
     */
    val node = findNodeAt(root, x, y)

    if (node == null) {
        /*
         * Nothing in the accessibility tree occupies
         * this location.
         *
         * Therefore it is probably wallpaper / empty
         * launcher space.
         */
        return true
    }

    Log.d(
        "TapWakeGesture",
        "Node at $x,$y = " +
            "class=${node.className} " +
            "text=${node.text} " +
            "contentDescription=${node.contentDescription}"
    )

    return false
}
private fun findNodeAt(
    node: android.view.accessibility.AccessibilityNodeInfo,
    x: Int,
    y: Int
): android.view.accessibility.AccessibilityNodeInfo? {

    val rect = android.graphics.Rect()

    node.getBoundsInScreen(rect)

    if (!rect.contains(x, y)) {
        return null
    }

    /*
     * Search children first because a child may be the
     * actual launcher icon occupying the coordinate.
     */
    for (i in 0 until node.childCount) {

        val child = node.getChild(i)
            ?: continue

        val result =
            findNodeAt(
                child,
                x,
                y
            )

        if (result != null) {
            return result
        }
    }

    /*
     * This node contains the coordinate and none of its
     * children does.
     */
    return node
}
}