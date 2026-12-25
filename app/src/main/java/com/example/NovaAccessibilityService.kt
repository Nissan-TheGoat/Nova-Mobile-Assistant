package com.example

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Path
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * AccessibilityService providing user-approved gestures (tap, long press, swipe, scroll),
 * global navigation actions, focused-field text input (ACTION_SET_TEXT), and app launching.
 * All coordinates are normalized 0..1000 with (0,0) at top-left.
 * Strictly blocks banking, payment, password manager, and system settings apps.
 */
class NovaAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: NovaAccessibilityService? = null
            private set

        private val blockedExactPackages = setOf(
            "com.android.settings",
            "com.samsung.android.spay",
            "com.google.android.apps.walletnfcrel",
            "com.google.android.apps.nbu.paisa.user",
            "com.paypal.android.p2pmobile",
            "com.venmo",
            "com.squareup.cash",
            "com.zellepay.zelle",
            "com.onepassword.android",
            "com.agilebits.onepassword",
            "com.x8bit.bitwarden",
            "com.lastpass.lpandroid",
            "keepass2android.keepass2android",
            "com.dashlane",
            "ch.proton.android.pass",
            "com.nordpass.android.app.password.manager",
            "com.android.vending",
        )

        private val blockedKeywords = listOf(
            "bank", "banking", "chase", "wellsfargo", "citibank", "bofa", "capitalone",
            "hsbc", "barclays", "santander", "revolut", "monzo", "hdfc", "icici", "sbi.",
            "kotak", "axisbank", "paytm", "phonepe", "bharatpe", "stripe", "paypal",
            "venmo", "cashapp", "wallet", "gpay", "applepay", "samsungpay", "password",
            "passman", "bitwarden", "1password", "lastpass", "keepass", "dashlane",
            "authenticator", "authy", "crypto", "coinbase", "binance", "metamask",
            "trustwallet", "robinhood", "schwab", "fidelity", "vanguard",
            ".settings", "settings.", "permissioncontroller",
        )

        fun isPackageBlocked(packageName: String): Boolean {
            val lower = packageName.lowercase()
            if (lower.isBlank()) return false
            if (lower in blockedExactPackages) return true
            if (lower == "com.android.settings" || lower.endsWith(".settings")) return true
            return blockedKeywords.any { lower.contains(it) }
        }

        fun getAppLabel(context: Context, packageName: String): String {
            return runCatching {
                val appInfo = context.packageManager.getApplicationInfo(packageName, 0)
                context.packageManager.getApplicationLabel(appInfo).toString()
            }.getOrDefault(packageName)
        }

        fun findLaunchablePackageByName(context: Context, query: String): Pair<String, String>? {
            val target = query.trim().lowercase()
            if (target.isEmpty()) return null
            val pm = context.packageManager
            val mainIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val resolved = pm.queryIntentActivities(mainIntent, PackageManager.MATCH_ALL)

            val apps = resolved.mapNotNull { info ->
                val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
                val label = info.loadLabel(pm).toString()
                pkg to label
            }.distinctBy { it.first }

            // Exact label match first
            apps.firstOrNull { it.second.equals(target, ignoreCase = true) }?.let { return it }
            // Label starts with query
            apps.firstOrNull { it.second.lowercase().startsWith(target) }?.let { return it }
            // Label or package contains query
            return apps.firstOrNull {
                it.second.lowercase().contains(target) || it.first.lowercase().contains(target)
            }
        }
    }

    @Volatile
    var currentPackage: String = ""
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        NovaState.setAccessibilityConnected(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString().orEmpty()
        if (pkg.isNotEmpty() && pkg != packageName && !pkg.startsWith("com.android.systemui")) {
            currentPackage = pkg
            NovaState.setActivePackage(pkg)
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        NovaState.setAccessibilityConnected(false)
        super.onDestroy()
    }

    fun isCurrentAppBlocked(): Boolean = isPackageBlocked(currentPackage)

    fun toPixelX(normX: Float): Float {
        val width = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        return (normX.coerceIn(0f, 1000f) / 1000f) * (width - 1)
    }

    fun toPixelY(normY: Float): Float {
        val height = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        return (normY.coerceIn(0f, 1000f) / 1000f) * (height - 1)
    }

    suspend fun performTap(normX: Float, normY: Float): Boolean {
        val path = Path().apply { moveTo(toPixelX(normX), toPixelY(normY)) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 65L)
        return dispatchAndAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun performLongPress(normX: Float, normY: Float): Boolean {
        val path = Path().apply { moveTo(toPixelX(normX), toPixelY(normY)) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 650L)
        return dispatchAndAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun performSwipe(x1: Float, y1: Float, x2: Float, y2: Float, durationMs: Long = 320L): Boolean {
        val path = Path().apply {
            moveTo(toPixelX(x1), toPixelY(y1))
            lineTo(toPixelX(x2), toPixelY(y2))
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs.coerceIn(120L, 1200L))
        return dispatchAndAwait(GestureDescription.Builder().addStroke(stroke).build())
    }

    suspend fun performScroll(direction: String): Boolean {
        return when (direction.trim().lowercase()) {
            "up" -> performSwipe(500f, 300f, 500f, 760f, 300L)
            "down" -> performSwipe(500f, 760f, 500f, 300f, 300L)
            "left" -> performSwipe(220f, 500f, 800f, 500f, 300L)
            "right" -> performSwipe(800f, 500f, 220f, 500f, 300L)
            else -> false
        }
    }

    fun performBackAction(): Boolean = performGlobalAction(GLOBAL_ACTION_BACK)
    fun performHomeAction(): Boolean = performGlobalAction(GLOBAL_ACTION_HOME)
    fun performRecentsAction(): Boolean = performGlobalAction(GLOBAL_ACTION_RECENTS)
    fun performNotificationsAction(): Boolean = performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)

    fun setTextInFocusedField(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        val target = focused ?: findFirstEditable(root) ?: return false
        if (target.isPassword) return false

        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        return target.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    private fun findFirstEditable(node: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.isEditable && !node.isPassword) return node
        for (i in 0 until node.childCount) {
            val found = findFirstEditable(node.getChild(i))
            if (found != null) return found
        }
        return null
    }

    private suspend fun dispatchAndAwait(gesture: GestureDescription): Boolean {
        return suspendCancellableCoroutine { cont ->
            val accepted = dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        if (cont.isActive) cont.resume(false)
                    }
                },
                null,
            )
            if (!accepted && cont.isActive) {
                cont.resume(false)
            }
        }
    }
}
