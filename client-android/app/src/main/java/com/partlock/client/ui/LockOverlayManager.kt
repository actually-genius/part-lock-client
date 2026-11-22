package com.partlock.client.ui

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
import com.partlock.client.data.PreferencesManager
import com.partlock.client.utils.EmergencyHelper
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
    private var isAdded = false

    fun isShowing(): Boolean = isAdded

    fun show(
        blockedPackage: String,
        remainingMillis: Long,
        expiresAt: Long = 0L,
        lockdownMode: String = PreferencesManager.LOCKDOWN_MODE_APPS
    ) {
        mainHandler.post {
            try {
                if (overlayView == null || !isAdded) {
                    overlayView = createOverlayView()
                    val params = WindowManager.LayoutParams(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.MATCH_PARENT,
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                        else
                            @Suppress("DEPRECATION")
                            WindowManager.LayoutParams.TYPE_PHONE,
                        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                        PixelFormat.TRANSLUCENT
                    ).apply {
                        gravity = Gravity.CENTER
                    }

                    windowManager.addView(overlayView, params)
                    isAdded = true
                }

                updateDetails(blockedPackage, remainingMillis, expiresAt, lockdownMode)
            } catch (e: Exception) {
                isAdded = false
            }
        }
    }

    fun updateDetails(
        blockedPackage: String,
        remainingMillis: Long,
        expiresAt: Long = 0L,
        lockdownMode: String = PreferencesManager.LOCKDOWN_MODE_APPS
    ) {
        mainHandler.post {
            val isFull = lockdownMode.contains("FULL", ignoreCase = true)
            modeTextView?.text = if (isFull) "MODE: FULL LOCKDOWN" else "MODE: APPS LOCKDOWN"
            modeTextView?.setTextColor(Color.parseColor(if (isFull) "#F43F5E" else "#38BDF8"))
            (modeTextView?.background as? GradientDrawable)?.apply {
                setColor(Color.parseColor(if (isFull) "#26F43F5E" else "#2038BDF8"))
                setStroke(dp(1), Color.parseColor(if (isFull) "#60F43F5E" else "#4038BDF8"))
            }

            val h = (remainingMillis / (1000 * 60 * 60)).coerceAtLeast(0)
            val m = ((remainingMillis / (1000 * 60)) % 60).coerceAtLeast(0)
            val s = ((remainingMillis / 1000) % 60).coerceAtLeast(0)
            timerTextView?.text = String.format("%02d:%02d:%02d", h, m, s)

            val cleanName = blockedPackage.substringAfterLast('.').replaceFirstChar { it.uppercase() }
            blockedPkgTextView?.text = "🚫 $cleanName is restricted during study focus"

            if (expiresAt > 0L) {
                val sdf = SimpleDateFormat("EEE, MMM d @ h:mm a", Locale.getDefault())
                expiryTextView?.text = "3-Day Auto Fail-Safe: ${sdf.format(Date(expiresAt))}"
            }
        }
    }

    fun hide() {
        mainHandler.post {
            try {
                if (isAdded && overlayView != null) {
                    windowManager.removeView(overlayView)
                }
            } catch (_: Exception) {
            } finally {
                isAdded = false
                overlayView = null
                modeTextView = null
                timerTextView = null
                blockedPkgTextView = null
                expiryTextView = null
            }
        }
    }

    private fun createOverlayView(): View {
        val theme = com.partlock.client.ui.theme.ThemePreferences(context).getTheme()
        val bgHex = when (theme) {
            com.partlock.client.ui.theme.AppTheme.DARK_PURPLE -> "#FF0B0813"
            com.partlock.client.ui.theme.AppTheme.CYAN -> "#FF05131A"
            com.partlock.client.ui.theme.AppTheme.GREEN -> "#FF05170E"
            com.partlock.client.ui.theme.AppTheme.RED -> "#FF170508"
        }

        val root = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_UP) {
                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    context.startActivity(homeIntent)
                    hide()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }.apply {
            setBackgroundColor(Color.parseColor(bgHex)) // Theme-aligned opaque backdrop
            isClickable = true
            isFocusable = true
            isFocusableInTouchMode = true
            fitsSystemWindows = true
        }

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(28), dp(48), dp(28), dp(28))
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        // Top Shield Icon
        val badge = TextView(context).apply {
            text = "🛡️"
            textSize = 48f
            gravity = Gravity.CENTER
            setPadding(0, dp(16), 0, dp(8))
        }
        container.addView(badge)

        // Title
        val title = TextView(context).apply {
            text = "Study Focus Active"
            setTextColor(Color.WHITE)
            textSize = 24f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(6))
        }
        container.addView(title)

        // Subtitle
        val subtitle = TextView(context).apply {
            text = "Distraction-free mode is enforced by your accountability controller."
            setTextColor(Color.parseColor("#94A3B8"))
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(12))
        }
        container.addView(subtitle)

        // Mode Indicator Badge
        modeTextView = TextView(context).apply {
            text = "MODE: APPS LOCKDOWN"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(4), dp(12), dp(4))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#2038BDF8"))
                cornerRadius = dp(12).toFloat()
                setStroke(dp(1), Color.parseColor("#4038BDF8"))
            }
        }
        container.addView(modeTextView)

        val modeSpace = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(10))
        }
        container.addView(modeSpace)

        // Blocked app warning
        blockedPkgTextView = TextView(context).apply {
            text = "🚫 App is restricted"
            setTextColor(Color.parseColor("#EF4444"))
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(8), dp(12), dp(8))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#26EF4444"))
                cornerRadius = dp(8).toFloat()
            }
        }
        container.addView(blockedPkgTextView)

        // Spacer
        val space1 = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(24))
        }
        container.addView(space1)

        // Countdown Card
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#1E293B"))
                cornerRadius = dp(16).toFloat()
                setStroke(dp(1), Color.parseColor("#334155"))
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val timerLabel = TextView(context).apply {
            text = "REMAINING FOCUS TIME"
            setTextColor(Color.parseColor("#64748B"))
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            letterSpacing = 0.08f
            gravity = Gravity.CENTER
        }
        card.addView(timerLabel)

        timerTextView = TextView(context).apply {
            text = "00:00:00"
            setTextColor(Color.parseColor("#38BDF8"))
            textSize = 38f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        card.addView(timerTextView)

        expiryTextView = TextView(context).apply {
            text = "3-Day Auto Fail-Safe Active"
            setTextColor(Color.parseColor("#10B981"))
            textSize = 12f
            gravity = Gravity.CENTER
        }
        card.addView(expiryTextView)

        container.addView(card)

        // Spacer weight 1 to push buttons to bottom
        val weightSpacer = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        }
        container.addView(weightSpacer)

        // Return Home Button
        val homeBtn = Button(context).apply {
            text = "Return to Home Screen"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#334155"))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                setMargins(0, dp(6), 0, dp(8))
            }
            setOnClickListener {
                val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                    addCategory(Intent.CATEGORY_HOME)
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK
                }
                context.startActivity(homeIntent)
                hide()
            }
        }
        container.addView(homeBtn)

        // Emergency Call Button
        val emergencyBtn = Button(context).apply {
            text = "📞 Emergency Call"
            setTextColor(Color.WHITE)
            textSize = 14f
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#EF4444"))
                cornerRadius = dp(12).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                dp(48)
            ).apply {
                setMargins(0, 0, 0, dp(6))
            }
            setOnClickListener {
                EmergencyHelper.openEmergencyDialer(context)
                hide()
            }
        }
        container.addView(emergencyBtn)

        root.addView(container)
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
