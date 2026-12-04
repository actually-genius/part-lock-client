package com.partlock.unified.sub

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.partlock.unified.sub.data.SubPreferences
import com.partlock.unified.utils.EmergencyHelper
import java.text.SimpleDateFormat
import java.util.*

class LockOverlayManager(private val context: Context) {

    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var overlayView: View? = null
    private var modeTextView: TextView? = null
    private var timerTextView: TextView? = null
    private var blockedPkgTextView: TextView? = null
    private var expiryTextView: TextView? = null
    private var homeBtn: Button? = null
    @Volatile
    private var isAdded = false
    private var isFullLockdownActive = false

    var onReturnHomeRequested: (() -> Unit)? = null

    fun isShowing(): Boolean = isAdded && (overlayView?.isAttachedToWindow ?: true)

    fun show(
        blockedPackage: String,
        remainingMillis: Long,
        expiresAt: Long = 0L,
        lockdownMode: String = SubPreferences.LOCKDOWN_MODE_APPS,
        showManualHomeHint: Boolean = false,
        onAfterAttached: (() -> Unit)? = null
    ) {
        val isFull = lockdownMode.contains("FULL", ignoreCase = true)
        mainHandler.post {
            try {
                val attached = overlayView != null && isAdded && (overlayView?.isAttachedToWindow != false)
                if (!attached) {
                    if (overlayView != null) {
                        try { windowManager.removeViewImmediate(overlayView) } catch (_: Exception) {}
                    }
                    overlayView = createOverlayView()
                    windowManager.addView(overlayView, buildLayoutParams(isFull))
                    isAdded = true
                } else if (isFull != isFullLockdownActive) {
                    try {
                        windowManager.updateViewLayout(overlayView, buildLayoutParams(isFull))
                    } catch (_: Exception) {}
                }

                applyDetailsOnMain(blockedPackage, remainingMillis, expiresAt, lockdownMode, showManualHomeHint)
                onAfterAttached?.invoke()
            } catch (e: Exception) {
                isAdded = false
                overlayView = null
            }
        }
    }

    fun updateDetails(
        blockedPackage: String,
        remainingMillis: Long,
        expiresAt: Long = 0L,
        lockdownMode: String = SubPreferences.LOCKDOWN_MODE_APPS,
        showManualHomeHint: Boolean = false
    ) {
        mainHandler.post {
            applyDetailsOnMain(blockedPackage, remainingMillis, expiresAt, lockdownMode, showManualHomeHint)
        }
    }

    private fun buildLayoutParams(isFullLockdown: Boolean): WindowManager.LayoutParams {
        var flags = WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        if (isFullLockdown) {
            @Suppress("DEPRECATION")
            flags = flags or WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        }
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_PHONE,
            flags,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
    }

    private fun applyDetailsOnMain(
        blockedPackage: String,
        remainingMillis: Long,
        expiresAt: Long,
        lockdownMode: String,
        showManualHomeHint: Boolean
    ) {
        val isFull = lockdownMode.contains("FULL", ignoreCase = true)
        isFullLockdownActive = isFull

        modeTextView?.text = if (isFull) "MODE: FULL LOCKDOWN" else "MODE: APPS LOCKDOWN"
        modeTextView?.setTextColor(Color.parseColor(if (isFull) "#F43F5E" else "#38BDF8"))
        (modeTextView?.background as? GradientDrawable)?.apply {
            setColor(Color.parseColor(if (isFull) "#26F43F5E" else "#2038BDF8"))
            setStroke(dp(1), Color.parseColor(if (isFull) "#60F43F5E" else "#4038BDF8"))
        }

        homeBtn?.visibility = if (isFull) View.GONE else View.VISIBLE

        val h = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
        val m = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
        val s = ((remainingMillis / 1000) % 60).coerceAtLeast(0)
        timerTextView?.text = String.format("%02d:%02d:%02d", h, m, s)

        if (isFull) {
            blockedPkgTextView?.text = "🚫 Device is completely locked for study focus"
        } else {
            val cleanName = resolveAppLabel(blockedPackage)
            blockedPkgTextView?.text = if (showManualHomeHint) {
                "🚫 $cleanName is restricted during study focus\nPress your phone's Home button to exit"
            } else {
                "🚫 $cleanName is restricted during study focus"
            }
        }

        if (expiresAt > 0L) {
            val sdf = SimpleDateFormat("EEE, MMM d @ h:mm a", Locale.getDefault())
            expiryTextView?.text = "Fail-Safe Auto Unlock: ${sdf.format(Date(expiresAt))}"
        }
    }

    private fun resolveAppLabel(packageName: String): String {
        if (packageName.isBlank()) return "This app"
        return try {
            val pm = context.packageManager
            val info = pm.getApplicationInfo(packageName, 0)
            pm.getApplicationLabel(info).toString().ifBlank { packageName }
        } catch (_: Exception) {
            packageName.substringAfterLast('.').replaceFirstChar { it.uppercase() }
        }
    }

    fun hide() {
        isAdded = false
        mainHandler.post {
            try {
                if (overlayView != null) {
                    windowManager.removeView(overlayView)
                }
            } catch (_: Exception) {
            } finally {
                isAdded = false
                overlayView = null
            }
        }
    }

    private fun handleReturnHomeAction() {
        val callback = onReturnHomeRequested
        if (callback != null) {
            callback.invoke()
        } else {
            hide()
            try {
                context.startActivity(EmergencyHelper.createHomeIntent(context))
            } catch (_: Exception) {}
        }
    }

    private fun createOverlayView(): View {
        val root = FrameLayout(context).apply {
            setBackgroundColor(Color.parseColor("#E6090514")) // Dark liquid glass obsidian tint
            isFocusable = true
            isFocusableInTouchMode = true
            setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event?.action == KeyEvent.ACTION_UP) {
                        if (!isFullLockdownActive) {
                            handleReturnHomeAction()
                        }
                    }
                    true
                } else {
                    false
                }
            }
        }

        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(32), dp(28), dp(32))

            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F0130E26"))
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), Color.parseColor("#44A855F7")) // Violet border accent
            }
        }

        val cardParams = FrameLayout.LayoutParams(
            dp(320),
            FrameLayout.LayoutParams.WRAP_CONTENT
        ).apply {
            gravity = Gravity.CENTER
        }

        // Shield Icon
        val iconText = TextView(context).apply {
            text = "🛡️"
            textSize = 44f
            gravity = Gravity.CENTER
        }
        card.addView(iconText)

        // Title
        val titleText = TextView(context).apply {
            text = "Study Focus Active"
            textSize = 22f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        }
        card.addView(titleText)

        // Subtitle
        val subText = TextView(context).apply {
            text = "Enforced by your accountability Dom"
            textSize = 13f
            setTextColor(Color.parseColor("#94A3B8"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(subText)

        // Lockdown Mode Badge
        modeTextView = TextView(context).apply {
            text = "MODE: APPS LOCKDOWN"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#38BDF8"))
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2038BDF8"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#4038BDF8"))
            }
        }
        card.addView(modeTextView)

        // Timer Display
        timerTextView = TextView(context).apply {
            text = "--:--:--"
            textSize = 34f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#A855F7"))
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }
        card.addView(timerTextView)

        // Blocked app warning
        blockedPkgTextView = TextView(context).apply {
            text = "Restricted application"
            textSize = 13f
            setTextColor(Color.parseColor("#CBD5E1"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(8))
        }
        card.addView(blockedPkgTextView)

        // Expiry notice
        expiryTextView = TextView(context).apply {
            text = "Fail-Safe: Max 3 Days"
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(20))
        }
        card.addView(expiryTextView)

        // Action Buttons Row
        val btnRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        // Home Button
        val hBtn = Button(context).apply {
            text = "Return Home"
            setTextColor(Color.WHITE)
            textSize = 13f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26334155"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#33FFFFFF"))
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginEnd = dp(6)
            }
            visibility = if (isFullLockdownActive) View.GONE else View.VISIBLE
            setOnClickListener {
                handleReturnHomeAction()
            }
        }
        homeBtn = hBtn
        btnRow.addView(hBtn)

        // Emergency Call Button
        val emgBtn = Button(context).apply {
            text = "Emergency"
            setTextColor(Color.WHITE)
            textSize = 13f
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CCDC2626"))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply {
                marginStart = dp(6)
            }
            setOnClickListener {
                EmergencyHelper.openEmergencyDialer(context)
            }
        }
        btnRow.addView(emgBtn)

        card.addView(btnRow)
        root.addView(card, cardParams)

        return root
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics
        ).toInt()
    }
}
