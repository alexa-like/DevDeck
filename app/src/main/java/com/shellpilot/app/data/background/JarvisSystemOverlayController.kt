package com.shellpilot.app.data.background

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.shellpilot.app.R
import com.shellpilot.app.domain.model.AgentLoopState
import com.shellpilot.app.domain.model.JarvisConfig
import com.shellpilot.app.domain.model.JarvisState
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Renders and updates the system-wide draggable circular JARVIS floating icon and expandable
 * notification/quick-approval card over other apps using [WindowManager].
 */
class JarvisSystemOverlayController(private val context: Context) {

  private val mainHandler = Handler(Looper.getMainLooper())
  private val windowManager: WindowManager? =
    context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager

  private var bubbleView: FrameLayout? = null
  private var bubbleParams: WindowManager.LayoutParams? = null
  private var badgeDotView: TextView? = null
  private var orbContainerView: FrameLayout? = null

  private var cardView: LinearLayout? = null
  private var cardParams: WindowManager.LayoutParams? = null
  private var isCardExpanded: Boolean = false
  private var lastAutoExpandedAlertId: String? = null

  private var latestLoopState: AgentLoopState = AgentLoopState.Idle
  private var latestJarvisState: JarvisState = JarvisState.IDLE
  private var latestConfig: JarvisConfig = JarvisConfig()
  private var latestAlert: BackgroundAlertState? = null
  private var latestProjectName: String = "ShellPilot"

  fun showOrUpdate(
    loopState: AgentLoopState,
    jarvisState: JarvisState,
    config: JarvisConfig,
    alert: BackgroundAlertState?,
    projectName: String,
  ) {
    latestLoopState = loopState
    latestJarvisState = jarvisState
    latestConfig = config
    latestAlert = alert
    latestProjectName = projectName

    mainHandler.post {
      if (!AgentBackgroundBridge.canDrawOverlays(context) || windowManager == null) {
        hideInternal()
        return@post
      }
      ensureBubbleAttached()
      updateBubbleVisuals()

      if (alert != null && alert.id != lastAutoExpandedAlertId) {
        lastAutoExpandedAlertId = alert.id
        isCardExpanded = true
      }

      if (isCardExpanded) {
        ensureCardAttached()
        bindCardContent()
      } else {
        removeCardView()
      }
    }
  }

  fun hide() {
    mainHandler.post { hideInternal() }
  }

  private fun hideInternal() {
    isCardExpanded = false
    removeCardView()
    removeBubbleView()
  }

  @SuppressLint("ClickableViewAccessibility")
  private fun ensureBubbleAttached() {
    if (bubbleView != null || windowManager == null) return

    val density = context.resources.displayMetrics.density
    val sizePx = (58 * density).roundToInt()
    val metrics = context.resources.displayMetrics
    val maxX = (metrics.widthPixels - sizePx - (12 * density).roundToInt()).coerceAtLeast(0)
    val minY = (48 * density).roundToInt()
    val maxY = (metrics.heightPixels - sizePx - (84 * density).roundToInt()).coerceAtLeast(minY)

    val params =
      WindowManager.LayoutParams(
        sizePx,
        sizePx,
        overlayWindowType(),
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
          WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
      ).apply {
        gravity = Gravity.TOP or Gravity.START
        x = (maxX * latestConfig.hudXFraction.coerceIn(0f, 1f)).roundToInt()
        y = (minY + (maxY - minY) * latestConfig.hudYFraction.coerceIn(0f, 1f)).roundToInt()
      }

    val root =
      FrameLayout(context).apply {
        contentDescription = context.getString(R.string.cd_jarvis_floating_overlay)
      }

    val orbContainer =
      FrameLayout(context).apply {
        elevation = 8 * density
        addView(
          ImageView(context).apply {
            setImageResource(R.drawable.ic_jarvis_orb)
            setColorFilter(Color.WHITE)
            val pad = (14 * density).roundToInt()
            setPadding(pad, pad, pad, pad)
          },
          FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT,
          ),
        )
      }
    val orbSizePx = (52 * density).roundToInt()
    root.addView(
      orbContainer,
      FrameLayout.LayoutParams(orbSizePx, orbSizePx, Gravity.CENTER),
    )

    val badge =
      TextView(context).apply {
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        background =
          GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor("#EF4444"))
            setStroke((1.5f * density).roundToInt(), Color.parseColor("#0B0D12"))
          }
        visibility = View.GONE
      }
    val badgeSizePx = (18 * density).roundToInt()
    root.addView(
      badge,
      FrameLayout.LayoutParams(badgeSizePx, badgeSizePx, Gravity.TOP or Gravity.END),
    )

    val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    var downRawX = 0f
    var downRawY = 0f
    var startX = 0
    var startY = 0
    var moved = false

    root.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawX = event.rawX
          downRawY = event.rawY
          startX = params.x
          startY = params.y
          moved = false
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dx = (event.rawX - downRawX).roundToInt()
          val dy = (event.rawY - downRawY).roundToInt()
          if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
            moved = true
          }
          if (moved) {
            val dm = context.resources.displayMetrics
            val limitX = (dm.widthPixels - sizePx).coerceAtLeast(0)
            val limitY = (dm.heightPixels - sizePx).coerceAtLeast(0)
            params.x = (startX + dx).coerceIn(0, limitX)
            params.y = (startY + dy).coerceIn(0, limitY)
            runCatching { windowManager?.updateViewLayout(root, params) }
          }
          true
        }
        MotionEvent.ACTION_UP -> {
          if (moved) {
            val dm = context.resources.displayMetrics
            val limitX = (dm.widthPixels - sizePx).coerceAtLeast(1)
            val limitY = (dm.heightPixels - sizePx).coerceAtLeast(1)
            val xFrac = (params.x.toFloat() / limitX.toFloat()).coerceIn(0f, 1f)
            val yFrac = (params.y.toFloat() / limitY.toFloat()).coerceIn(0f, 1f)
            AgentBackgroundBridge.persistHudPosition(xFrac, yFrac)
            if (isCardExpanded) {
              ensureCardAttached()
              bindCardContent()
            }
          } else {
            isCardExpanded = !isCardExpanded
            if (isCardExpanded) {
              ensureCardAttached()
              bindCardContent()
            } else {
              removeCardView()
            }
          }
          true
        }
        else -> false
      }
    }

    runCatching {
      windowManager?.addView(root, params)
      bubbleView = root
      bubbleParams = params
      orbContainerView = orbContainer
      badgeDotView = badge
    }
  }

  private fun updateBubbleVisuals() {
    val density = context.resources.displayMetrics.density
    val ringColors: IntArray
    val strokeColor: Int
    when {
      latestAlert is BackgroundAlertState.PendingApproval -> {
        ringColors = intArrayOf(Color.parseColor("#D97706"), Color.parseColor("#F59E0B"))
        strokeColor = Color.parseColor("#FDE68A")
      }
      latestAlert is BackgroundAlertState.AgentCompleted -> {
        val isErr = (latestAlert as BackgroundAlertState.AgentCompleted).isError
        ringColors =
          if (isErr) intArrayOf(Color.parseColor("#B91C1C"), Color.parseColor("#EF4444"))
          else intArrayOf(Color.parseColor("#059669"), Color.parseColor("#10B981"))
        strokeColor = if (isErr) Color.parseColor("#FCA5A5") else Color.parseColor("#A7F3D0")
      }
      latestAlert is BackgroundAlertState.AppUpdateAvailable -> {
        ringColors = intArrayOf(Color.parseColor("#6D28D9"), Color.parseColor("#8B5CF6"))
        strokeColor = Color.parseColor("#DDD6FE")
      }
      latestLoopState.isActiveExecution() || latestJarvisState != JarvisState.IDLE -> {
        ringColors = intArrayOf(Color.parseColor("#0284C7"), Color.parseColor("#06B6D4"))
        strokeColor = Color.parseColor("#BAE6FD")
      }
      else -> {
        ringColors = intArrayOf(Color.parseColor("#1D4ED8"), Color.parseColor("#4F46E5"))
        strokeColor = Color.parseColor("#93C5FD")
      }
    }

    orbContainerView?.background =
      GradientDrawable(GradientDrawable.Orientation.TL_BR, ringColors).apply {
        shape = GradientDrawable.OVAL
        setStroke((2 * density).roundToInt(), strokeColor)
      }

    badgeDotView?.apply {
      when (latestAlert) {
        is BackgroundAlertState.PendingApproval -> {
          text = "!"
          visibility = View.VISIBLE
        }
        is BackgroundAlertState.AgentCompleted -> {
          text = if ((latestAlert as BackgroundAlertState.AgentCompleted).isError) "!" else "✓"
          visibility = View.VISIBLE
        }
        is BackgroundAlertState.AppUpdateAvailable -> {
          text = "↑"
          visibility = View.VISIBLE
        }
        null -> visibility = View.GONE
      }
    }
  }

  private fun ensureCardAttached() {
    if (windowManager == null) return
    val density = context.resources.displayMetrics.density
    val dm = context.resources.displayMetrics
    val cardWidth = (316 * density).roundToInt().coerceAtMost((dm.widthPixels * 0.9f).roundToInt())

    if (cardView == null) {
      val params =
        WindowManager.LayoutParams(
          cardWidth,
          WindowManager.LayoutParams.WRAP_CONTENT,
          overlayWindowType(),
          WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
          PixelFormat.TRANSLUCENT,
        ).apply {
          gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
          y = computeCardYOffset()
        }
      val container =
        LinearLayout(context).apply {
          orientation = LinearLayout.VERTICAL
          val pad = (14 * density).roundToInt()
          setPadding(pad, pad, pad, pad)
          elevation = 12 * density
          background =
            GradientDrawable().apply {
              cornerRadius = 18 * density
              setColor(Color.parseColor("#F5111622"))
              setStroke((1 * density).roundToInt(), Color.parseColor("#334155"))
            }
        }
      runCatching {
        windowManager?.addView(container, params)
        cardView = container
        cardParams = params
      }
    } else {
      cardParams?.let { params ->
        params.y = computeCardYOffset()
        val currentCard = cardView
        if (currentCard != null) {
          runCatching { windowManager?.updateViewLayout(currentCard, params) }
        }
      }
    }
  }

  private fun computeCardYOffset(): Int {
    val density = context.resources.displayMetrics.density
    val dm = context.resources.displayMetrics
    val bubbleY = bubbleParams?.y ?: (80 * density).roundToInt()
    return if (bubbleY > dm.heightPixels / 2) {
      (bubbleY - (220 * density).roundToInt()).coerceAtLeast((52 * density).roundToInt())
    } else {
      (bubbleY + (66 * density).roundToInt()).coerceAtMost(dm.heightPixels - (220 * density).roundToInt())
    }
  }

  private fun bindCardContent() {
    val root = cardView ?: return
    val density = context.resources.displayMetrics.density
    root.removeAllViews()

    // Header Row
    val header =
      LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
      }
    val headerTitles =
      LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
      }
    headerTitles.addView(
      TextView(context).apply {
        text = "JARVIS · $latestProjectName"
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }
    )
    headerTitles.addView(
      TextView(context).apply {
        text = statusSubtitleText()
        setTextColor(Color.parseColor("#93C5FD"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
      }
    )
    header.addView(headerTitles)

    val collapseBtn =
      TextView(context).apply {
        text = "✕"
        setTextColor(Color.parseColor("#94A3B8"))
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        gravity = Gravity.CENTER
        val hit = (36 * density).roundToInt()
        layoutParams = LinearLayout.LayoutParams(hit, hit)
        setOnClickListener {
          isCardExpanded = false
          removeCardView()
        }
      }
    header.addView(collapseBtn)
    root.addView(header)

    val alert = latestAlert
    if (alert != null) {
      val divider =
        View(context).apply {
          setBackgroundColor(Color.parseColor("#243044"))
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT,
              (1 * density).roundToInt().coerceAtLeast(1),
            ).apply {
              topMargin = (10 * density).roundToInt()
              bottomMargin = (10 * density).roundToInt()
            }
        }
      root.addView(divider)

      when (alert) {
        is BackgroundAlertState.PendingApproval -> {
          root.addView(
            TextView(context).apply {
              text = "${alert.riskLabel} RISK · ${alert.title}"
              setTextColor(Color.parseColor("#FBBF24"))
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
              typeface = Typeface.DEFAULT_BOLD
            }
          )
          root.addView(
            TextView(context).apply {
              text = alert.detail
              setTextColor(Color.parseColor("#E2E8F0"))
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
              maxLines = 4
              ellipsize = TextUtils.TruncateAt.END
              layoutParams =
                LinearLayout.LayoutParams(
                  LinearLayout.LayoutParams.MATCH_PARENT,
                  LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                  topMargin = (4 * density).roundToInt()
                  bottomMargin = (10 * density).roundToInt()
                }
            }
          )

          val actionsRow =
            LinearLayout(context).apply {
              orientation = LinearLayout.HORIZONTAL
            }
          actionsRow.addView(
            pillButton(
              label = context.getString(R.string.action_accept),
              bgHex = "#10B981",
              textHex = "#FFFFFF",
              weight = 1f,
            ) {
              AgentBackgroundBridge.approveCurrentAlert(allowSession = false)
            }
          )
          actionsRow.addView(horizontalGap(6))
          actionsRow.addView(
            pillButton(
              label = context.getString(R.string.action_session_short),
              bgHex = "#1E3A8A",
              textHex = "#DBEAFE",
              weight = 1f,
            ) {
              AgentBackgroundBridge.approveCurrentAlert(allowSession = true)
            }
          )
          actionsRow.addView(horizontalGap(6))
          actionsRow.addView(
            pillButton(
              label = context.getString(R.string.action_decline),
              bgHex = "#7F1D1D",
              textHex = "#FEE2E2",
              weight = 1f,
            ) {
              AgentBackgroundBridge.declineCurrentAlert()
            }
          )
          root.addView(actionsRow)
        }

        is BackgroundAlertState.AgentCompleted -> {
          root.addView(
            TextView(context).apply {
              text = alert.title
              setTextColor(
                if (alert.isError) Color.parseColor("#FCA5A5") else Color.parseColor("#34D399")
              )
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
              typeface = Typeface.DEFAULT_BOLD
            }
          )
          root.addView(
            TextView(context).apply {
              text = alert.summary
              setTextColor(Color.parseColor("#E2E8F0"))
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
              maxLines = 4
              ellipsize = TextUtils.TruncateAt.END
              layoutParams =
                LinearLayout.LayoutParams(
                  LinearLayout.LayoutParams.MATCH_PARENT,
                  LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                  topMargin = (4 * density).roundToInt()
                  bottomMargin = (10 * density).roundToInt()
                }
            }
          )
          val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
          actionsRow.addView(
            pillButton(
              label = "Open App",
              bgHex = "#2563EB",
              textHex = "#FFFFFF",
              weight = 1f,
            ) {
              isCardExpanded = false
              removeCardView()
              AgentBackgroundBridge.openApp(context)
            }
          )
          actionsRow.addView(horizontalGap(8))
          actionsRow.addView(
            pillButton(
              label = context.getString(R.string.action_dismiss),
              bgHex = "#1E293B",
              textHex = "#CBD5E1",
              weight = 1f,
            ) {
              AgentBackgroundBridge.dismissCurrentAlert()
              isCardExpanded = false
              removeCardView()
            }
          )
          root.addView(actionsRow)
        }

        is BackgroundAlertState.AppUpdateAvailable -> {
          root.addView(
            TextView(context).apply {
              text = "Update Ready · v${alert.versionName}"
              setTextColor(Color.parseColor("#C4B5FD"))
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
              typeface = Typeface.DEFAULT_BOLD
            }
          )
          root.addView(
            TextView(context).apply {
              text = alert.summary
              setTextColor(Color.parseColor("#E2E8F0"))
              setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
              maxLines = 3
              ellipsize = TextUtils.TruncateAt.END
              layoutParams =
                LinearLayout.LayoutParams(
                  LinearLayout.LayoutParams.MATCH_PARENT,
                  LinearLayout.LayoutParams.WRAP_CONTENT,
                ).apply {
                  topMargin = (4 * density).roundToInt()
                  bottomMargin = (10 * density).roundToInt()
                }
            }
          )
          val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
          actionsRow.addView(
            pillButton(
              label = if (alert.downloadedApkPath != null) "Install Update" else "Update Now",
              bgHex = "#7C3AED",
              textHex = "#FFFFFF",
              weight = 1f,
            ) {
              isCardExpanded = false
              removeCardView()
              AgentBackgroundBridge.requestUpdateFromOverlay(context)
            }
          )
          actionsRow.addView(horizontalGap(8))
          actionsRow.addView(
            pillButton(
              label = context.getString(R.string.action_dismiss),
              bgHex = "#1E293B",
              textHex = "#CBD5E1",
              weight = 1f,
            ) {
              AgentBackgroundBridge.dismissCurrentAlert()
              isCardExpanded = false
              removeCardView()
            }
          )
          root.addView(actionsRow)
        }
      }
    } else {
      // Quick JARVIS & App shortcuts when no urgent alert is open
      val statusDetail =
        when (val loop = latestLoopState) {
          is AgentLoopState.Thinking -> "Step ${loop.step}: ${loop.detail}"
          is AgentLoopState.ExecutingTool -> "Running ${loop.toolName} (${loop.target})"
          is AgentLoopState.Observing -> "Observing ${loop.toolName}: ${loop.summary}"
          else -> "Agent standing by. Tap Ask JARVIS or Open App anytime."
        }
      root.addView(
        TextView(context).apply {
          text = statusDetail
          setTextColor(Color.parseColor("#CBD5E1"))
          setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
          maxLines = 3
          ellipsize = TextUtils.TruncateAt.END
          layoutParams =
            LinearLayout.LayoutParams(
              LinearLayout.LayoutParams.MATCH_PARENT,
              LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply {
              topMargin = (8 * density).roundToInt()
              bottomMargin = (10 * density).roundToInt()
            }
        }
      )
      val actionsRow = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
      actionsRow.addView(
        pillButton(
          label = "Ask JARVIS",
          bgHex = "#2563EB",
          textHex = "#FFFFFF",
          weight = 1f,
        ) {
          isCardExpanded = false
          removeCardView()
          AgentBackgroundBridge.requestOpenJarvis(context, startVoice = true)
        }
      )
      actionsRow.addView(horizontalGap(8))
      actionsRow.addView(
        pillButton(
          label = "Open App",
          bgHex = "#1E293B",
          textHex = "#F8FAFC",
          weight = 1f,
        ) {
          isCardExpanded = false
          removeCardView()
          AgentBackgroundBridge.openApp(context)
        }
      )
      root.addView(actionsRow)
    }
  }

  private fun statusSubtitleText(): String =
    when (val loop = latestLoopState) {
      is AgentLoopState.Thinking -> "Agent Thinking · Step ${loop.step}"
      is AgentLoopState.ExecutingTool -> "Executing ${loop.toolName}"
      is AgentLoopState.Observing -> "Inspecting ${loop.toolName}"
      is AgentLoopState.AwaitingApproval -> "Needs Permission"
      is AgentLoopState.AwaitingConnectorApproval -> "Needs Connector Permission"
      is AgentLoopState.Completed -> "Task Finished"
      is AgentLoopState.Error -> "Run Error"
      else ->
        when (latestJarvisState) {
          JarvisState.LISTENING -> "JARVIS Listening..."
          JarvisState.THINKING -> "JARVIS Reasoning..."
          JarvisState.SPEAKING -> "JARVIS Speaking..."
          JarvisState.EXECUTING -> "JARVIS Executing..."
          JarvisState.IDLE -> "Floating Over Apps"
        }
    }

  private fun pillButton(
    label: String,
    bgHex: String,
    textHex: String,
    weight: Float,
    onClick: () -> Unit,
  ): Button {
    val density = context.resources.displayMetrics.density
    return Button(context).apply {
      text = label
      isAllCaps = false
      setTextColor(Color.parseColor(textHex))
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
      typeface = Typeface.DEFAULT_BOLD
      minimumHeight = (38 * density).roundToInt()
      minHeight = (38 * density).roundToInt()
      setPadding((10 * density).roundToInt(), (6 * density).roundToInt(), (10 * density).roundToInt(), (6 * density).roundToInt())
      background =
        GradientDrawable().apply {
          cornerRadius = 10 * density
          setColor(Color.parseColor(bgHex))
        }
      layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight)
      setOnClickListener { onClick() }
    }
  }

  private fun horizontalGap(dp: Int): View {
    val density = context.resources.displayMetrics.density
    return View(context).apply {
      layoutParams = LinearLayout.LayoutParams((dp * density).roundToInt(), 1)
    }
  }

  private fun overlayWindowType(): Int =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
    } else {
      @Suppress("DEPRECATION")
      WindowManager.LayoutParams.TYPE_PHONE
    }

  private fun removeBubbleView() {
    val view = bubbleView ?: return
    runCatching { windowManager?.removeViewImmediate(view) }
    bubbleView = null
    bubbleParams = null
    orbContainerView = null
    badgeDotView = null
  }

  private fun removeCardView() {
    val view = cardView ?: return
    runCatching { windowManager?.removeViewImmediate(view) }
    cardView = null
    cardParams = null
  }
}
