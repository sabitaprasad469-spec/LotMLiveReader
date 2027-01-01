package com.lotm.livereader

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.speech.tts.TextToSpeech
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import java.util.Locale

class LiveReaderService : AccessibilityService(), TextToSpeech.OnInitListener {

    private lateinit var windowManager: WindowManager
    private lateinit var floatingBtn: Button
    private lateinit var tts: TextToSpeech

    private var isReading = false
    private val spokenLines = LinkedHashSet<String>()
    private var lastScrapeTime = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        tts = TextToSpeech(this, this)
        setupFloatingBubble()
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            tts.language = Locale.UK // British cadence for LotM feel
            tts.setPitch(0.78f)      // Deeper baritone tone
            tts.setSpeechRate(0.88f) // Deliberate, mysterious pacing
        }
    }

    private fun setupFloatingBubble() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        floatingBtn = Button(this).apply {
            text = "PLAY"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E1E2E"))
            alpha = 0.9f
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 300
        }

        floatingBtn.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var touchX = 0f
            private var touchY = 0f
            private var moved = false

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - touchX).toInt()
                        val dy = (event.rawY - touchY).toInt()
                        if (Math.abs(dx) > 10 || Math.abs(dy) > 10) moved = true
                        params.x = initialX + dx
                        params.y = initialY + dy
                        windowManager.updateViewLayout(floatingBtn, params)
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) toggleReading()
                        return true
                    }
                }
                return false
            }
        })

        windowManager.addView(floatingBtn, params)
    }

    private fun toggleReading() {
        isReading = !isReading
        if (isReading) {
            floatingBtn.text = "STOP"
            floatingBtn.setBackgroundColor(Color.parseColor("#8B0000"))
            spokenLines.clear()
            readCurrentScreen()
        } else {
            floatingBtn.text = "PLAY"
            floatingBtn.setBackgroundColor(Color.parseColor("#1E1E2E"))
            tts.stop()
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!isReading) return
        val now = System.currentTimeMillis()
        // Throttle live scraping so fast scrolling doesn't flood TTS
        if (now - lastScrapeTime > 700) {
            lastScrapeTime = now
            readCurrentScreen()
        }
    }

    private fun readCurrentScreen() {
        val root = rootInActiveWindow ?: return
        val lines = mutableListOf<String>()
        collectText(root, lines)

        for (line in lines) {
            val clean = line.trim()
            if (clean.length > 8 && spokenLines.add(clean)) {
                tts.speak(clean, TextToSpeech.QUEUE_ADD, null, clean.hashCode().toString())
            }
        }
        // Keep memory bounded
        while (spokenLines.size > 300) {
            val first = spokenLines.iterator().next()
            spokenLines.remove(first)
        }
    }

    private fun collectText(node: AccessibilityNodeInfo?, out: MutableList<String>) {
        if (node == null) return
        node.text?.toString()?.let { if (it.isNotBlank()) out.add(it) }
        for (i in 0 until node.childCount) {
            collectText(node.getChild(i), out)
        }
    }

    override fun onInterrupt() {
        tts.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::tts.isInitialized) tts.shutdown()
        if (::floatingBtn.isInitialized) windowManager.removeView(floatingBtn)
    }
}
