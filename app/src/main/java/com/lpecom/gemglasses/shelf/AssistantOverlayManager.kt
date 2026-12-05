package com.lpecom.gemglasses.shelf

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.lpecom.gemglasses.MainActivity
import com.lpecom.gemglasses.R
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Floating draggable round Gemini bubble (`TYPE_APPLICATION_OVERLAY`).
 * Docks unobtrusively on the screen edge so bottom app UI (WhatsApp chat bar,
 * keyboard, etc.) is never blocked. Tap the bubble to expand/collapse crisp
 * vector controls (Speaker, Screen Share, Stop) or open the app on long/double tap.
 */
@Singleton
class AssistantOverlayManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var rootContainer: LinearLayout? = null
    private var controlsContainer: LinearLayout? = null
    private var orbFrame: FrameLayout? = null
    private var sparkleIcon: ImageView? = null
    private var speakerBtn: ImageView? = null
    private var screenBtn: ImageView? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var pulseAnimator: ValueAnimator? = null

    private var isShowing = false
    private var isExpanded = false
    private var isListeningState = false

    @Volatile var isOverlayActive: Boolean = false
        private set

    var onStopClick: (() -> Unit)? = null
    var onToggleSpeaker: (() -> Unit)? = null
    var onToggleScreenShare: (() -> Unit)? = null
    var onPickFiles: (() -> Unit)? = null

    fun show(status: String = "Connecting…", subtitle: String = "") {
        mainHandler.post {
            if (!Settings.canDrawOverlays(context)) return@post
            if (rootContainer == null) buildBubbleView()

            isListeningState = status.equals("Listening", ignoreCase = true)
            updateOrbTint()

            if (!isShowing && rootContainer != null) {
                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }

                val params = WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT,
                ).apply {
                    gravity = Gravity.TOP or Gravity.END
                    x = dp(12)
                    y = dp(140)
                }
                windowParams = params

                try {
                    windowManager.addView(rootContainer, params)
                    isShowing = true
                    isOverlayActive = true
                    startPulse()
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to mount bubble overlay: ${e.message}", e)
                }
            }
        }
    }

    fun update(status: String, subtitle: String? = null) {
        mainHandler.post {
            if (!isShowing) return@post
            isListeningState = status.equals("Listening", ignoreCase = true) ||
                status.equals("Gemini", ignoreCase = true) ||
                status.equals("You", ignoreCase = true)
            updateOrbTint()
        }
    }

    fun setControlStates(speakerOn: Boolean, screenSharing: Boolean) {
        mainHandler.post {
            speakerBtn?.apply {
                setImageResource(if (speakerOn) R.drawable.ic_speaker_on else R.drawable.ic_speaker_off)
                background = circleBg(if (speakerOn) "#1A73E8" else "#D9151B29", "#4D8AB4F8")
            }
            screenBtn?.apply {
                background = circleBg(if (screenSharing) "#1E8E3E" else "#D9151B29", "#4D8AB4F8")
            }
        }
    }

    fun hide() {
        mainHandler.post {
            pulseAnimator?.cancel()
            pulseAnimator = null
            isExpanded = false
            controlsContainer?.visibility = View.GONE
            if (isShowing && rootContainer != null) {
                try {
                    windowManager.removeView(rootContainer)
                } catch (_: Exception) {}
                isShowing = false
                isOverlayActive = false
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildBubbleView() {
        val outerBorder = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            intArrayOf(
                Color.parseColor("#4285F4"),
                Color.parseColor("#9B72CB"),
                Color.parseColor("#D96570"),
            ),
        ).apply {
            shape = GradientDrawable.OVAL
        }

        val innerCircle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EB101522"))
        }

        sparkleIcon = ImageView(context).apply {
            setImageResource(R.drawable.ic_gemini_sparkle)
            setColorFilter(Color.parseColor("#A8C7FA"))
            val pad = dp(12)
            setPadding(pad, pad, pad, pad)
        }

        val innerOrb = FrameLayout(context).apply {
            background = innerCircle
            addView(
                sparkleIcon,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
        }

        orbFrame = FrameLayout(context).apply {
            background = outerBorder
            elevation = dp(10).toFloat()
            val stroke = dp(2)
            setPadding(stroke, stroke, stroke, stroke)
            layoutParams = LinearLayout.LayoutParams(dp(54), dp(54))
            addView(
                innerOrb,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT,
                ),
            )
            setupDragAndTap(this)
        }

        controlsContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            visibility = if (isExpanded) View.VISIBLE else View.GONE
            setPadding(0, dp(8), 0, 0)

            speakerBtn = buildVectorButton(
                resId = R.drawable.ic_speaker_off,
                bgHex = "#D9151B29",
                tintHex = "#FFFFFF",
            ) { onToggleSpeaker?.invoke() }.also { addView(it) }

            screenBtn = buildVectorButton(
                resId = R.drawable.ic_screen_share,
                bgHex = "#D9151B29",
                tintHex = "#FFFFFF",
            ) { onToggleScreenShare?.invoke() }.also { addView(it) }

            addView(
                buildVectorButton(
                    resId = R.drawable.ic_folder,
                    bgHex = "#D9151B29",
                    tintHex = "#8AB4F8",
                ) { onPickFiles?.invoke() },
            )

            addView(
                buildVectorButton(
                    resId = R.drawable.ic_close,
                    bgHex = "#E63B1D26",
                    tintHex = "#FCA5A5",
                ) {
                    onStopClick?.invoke()
                    hide()
                },
            )
        }

        rootContainer = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(orbFrame)
            addView(controlsContainer)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDragAndTap(view: View) {
        var initialX = 0
        var initialY = 0
        var touchX = 0f
        var touchY = 0f
        var moved = false
        var lastTapMs = 0L

        view.setOnTouchListener { _, event ->
            val params = windowParams ?: return@setOnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - touchX).toInt()
                    val dy = (event.rawY - touchY).toInt()
                    if (abs(dx) > 10 || abs(dy) > 10) moved = true
                    if (moved) {
                        // Gravity is TOP | END, so dragging left increases x.
                        params.x = (initialX - dx).coerceAtLeast(0)
                        params.y = (initialY + dy).coerceAtLeast(0)
                        runCatching { windowManager.updateViewLayout(rootContainer, params) }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val now = System.currentTimeMillis()
                        if (now - lastTapMs < 320L) {
                            openMainApp()
                        } else {
                            isExpanded = !isExpanded
                            controlsContainer?.visibility = if (isExpanded) View.VISIBLE else View.GONE
                        }
                        lastTapMs = now
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun openMainApp() {
        context.startActivity(
            Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            },
        )
    }

    private fun buildVectorButton(
        resId: Int,
        bgHex: String,
        tintHex: String,
        onClick: () -> Unit,
    ): ImageView = ImageView(context).apply {
        setImageResource(resId)
        setColorFilter(Color.parseColor(tintHex))
        val pad = dp(9)
        setPadding(pad, pad, pad, pad)
        background = circleBg(bgHex, "#33FFFFFF")
        elevation = dp(6).toFloat()
        layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
            topMargin = dp(8)
        }
        setOnClickListener { onClick() }
    }

    private fun circleBg(fillHex: String, strokeHex: String) = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor(fillHex))
        setStroke(dp(1), Color.parseColor(strokeHex))
    }

    private fun updateOrbTint() {
        val color = if (isListeningState) "#A8C7FA" else "#FCD34D"
        sparkleIcon?.setColorFilter(Color.parseColor(color))
    }

    private fun startPulse() {
        pulseAnimator?.cancel()
        pulseAnimator = ValueAnimator.ofFloat(0.84f, 1.04f).apply {
            duration = 950L
            repeatMode = ValueAnimator.REVERSE
            repeatCount = ValueAnimator.INFINITE
            interpolator = AccelerateDecelerateInterpolator()
            addUpdateListener { anim ->
                val v = anim.animatedValue as Float
                sparkleIcon?.scaleX = v
                sparkleIcon?.scaleY = v
            }
            start()
        }
    }

    private fun dp(value: Int): Int =
        (value * context.resources.displayMetrics.density).toInt()

    private companion object {
        const val TAG = "AssistantOverlay"
    }
}
