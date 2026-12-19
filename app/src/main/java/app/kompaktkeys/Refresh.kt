package app.kompaktkeys

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager

/**
 * Clears E Ink ghosting the way a full refresh does: the whole screen goes black, then white, then back to what was
 * there, so every pixel is redrawn. (MuditaOS's own refresh command is kept for system apps.) Drawn in an accessibility
 * overlay that takes no touches.
 */
class Refresh(private val service: AccessibilityService) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private var cover: View? = null

    fun flash() {
        if (cover != null) return
        val v = View(service).apply { setBackgroundColor(Color.BLACK) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        ).apply {
            // Android 11 on (the Kompakt is 12); older phones keep their defaults.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                fitInsetsTypes = 0
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        }
        if (runCatching { windows.addView(v, params) }.isFailure) return
        cover = v
        main.postDelayed({ v.setBackgroundColor(Color.WHITE) }, STEP_MS)
        main.postDelayed({ runCatching { windows.removeView(v) }; cover = null }, STEP_MS * 2)
    }

    companion object {
        /** Long enough for the panel to draw each colour fully. */
        private const val STEP_MS = 250L
    }
}
