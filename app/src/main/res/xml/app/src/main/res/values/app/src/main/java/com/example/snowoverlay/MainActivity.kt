package com.example.snowoverlay

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import kotlin.math.sin
import kotlin.random.Random

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(56, 200, 56, 56)
        }
        val title = TextView(this).apply { text = "❄️ Снег поверх обоев"; textSize = 24f }
        val status = TextView(this).apply { textSize = 15f; setPadding(0, 24, 0, 48) }

        fun refreshStatus() {
            val overlay = Settings.canDrawOverlays(this)
            val acc = isAccessibilityEnabled()
            status.text = "Разрешение поверх окон: " + (if (overlay) "✅" else "❌") + "\nСлужба отслеживания: " + (if (acc) "✅" else "❌")
        }

        layout.addView(title)
        layout.addView(status)
        layout.addView(Button(this).apply {
            text = "1. Разрешить поверх окон"
            setOnClickListener { startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))) }
        })
        layout.addView(Button(this).apply {
            text = "2. Включить отслеживание"
            setOnClickListener { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        })
        layout.addView(Button(this).apply {
            text = "3. Включить снег"
            setOnClickListener {
                if (!Settings.canDrawOverlays(this@MainActivity)) {
                    Toast.makeText(this@MainActivity, "Сначала разреши поверх окон", Toast.LENGTH_SHORT).show()
                } else if (!isAccessibilityEnabled()) {
                    Toast.makeText(this@MainActivity, "Сначала включи службу", Toast.LENGTH_SHORT).show()
                } else {
                    SnowService.start(this@MainActivity)
                    Toast.makeText(this@MainActivity, "❄️ Снег включён", Toast.LENGTH_SHORT).show()
                }
            }
        })
        layout.addView(Button(this).apply {
            text = "Выключить снег"
            setOnClickListener { SnowService.stop(this@MainActivity); Toast.makeText(this@MainActivity, "Снег выключен", Toast.LENGTH_SHORT).show() }
        })
        setContentView(layout)
        refreshStatus()
    }
    override fun onResume() { super.onResume(); recreate() }
    private fun isAccessibilityEnabled(): Boolean {
        val service = "$packageName/${HomeDetectorService::class.java.name}"
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.contains(service)
    }
}

class HomeDetectorService : AccessibilityService() {
    companion object { @Volatile var isHomeVisible = true }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        event ?: return
        val pkg = event.packageName?.toString() ?: return
        val launchers = setOf("com.android.launcher", "com.android.launcher2", "com.android.launcher3", "com.google.android.apps.nexuslauncher", "com.miui.home", "com.sec.android.app.launcher", "com.huawei.android.launcher", "com.oneplus.launcher", "com.teslacoilsw.launcher", "com.microsoft.launcher", "com.big.launcher")
        isHomeVisible = launchers.any { pkg.contains(it) }
        SnowService.setVisible(isHomeVisible)
    }
    override fun onInterrupt() {}
}

class SnowService : android.app.Service() {
    companion object {
        @Volatile private var instance: SnowService? = null
        @Volatile private var homeVisible = true
        fun start(ctx: Context) { ctx.startService(Intent(ctx, SnowService::class.java)) }
        fun stop(ctx: Context) { ctx.stopService(Intent(ctx, SnowService::class.java)) }
        fun setVisible(visible: Boolean) { homeVisible = visible; instance?.view?.visibility = if (visible) View.VISIBLE else View.GONE }
    }
    lateinit var view: SnowView
    override fun onBind(intent: Intent?) = null
    override fun onCreate() {
        super.onCreate()
        instance = this
        view = SnowView(this)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        (getSystemService(WINDOW_SERVICE) as WindowManager).addView(view, params)
        view.visibility = if (homeVisible) View.VISIBLE else View.GONE
    }
    override fun onDestroy() {
        super.onDestroy()
        try { (getSystemService(WINDOW_SERVICE) as WindowManager).removeView(view) } catch (_: Exception) {}
        instance = null
    }
}

class SnowView(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.FILL }
    private val handler = Handler(Looper.getMainLooper())
    private val flakes = mutableListOf<Flake>()
    private var w = 0
    private var h = 0
    private data class Flake(var x: Float, var y: Float, val r: Float, val speed: Float, val drift: Float, var phase: Float)
    private val runnable = object : Runnable {
        override fun run() { if (visibility == VISIBLE) { update(); invalidate() }; handler.postDelayed(this, 16) }
    }
    init { setLayerType(LAYER_TYPE_SOFTWARE, null); handler.post(runnable) }
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        this.w = w; this.h = h; flakes.clear()
        val count = ((w * h) / 8000).coerceIn(40, 250)
        repeat(count) { flakes.add(newFlake(true)) }
    }
    private fun newFlake(randomY: Boolean = false): Flake {
        val r = Random.nextFloat() * 4f + 1.5f
        return Flake(Random.nextFloat() * w, if (randomY) Random.nextFloat() * h else -10f, r, r * 0.8f + Random.nextFloat() * 1.2f, (Random.nextFloat() - 0.5f) * 0.6f, Random.nextFloat() * 6.28f)
    }
    private fun update() {
        for (f in flakes) {
            f.y += f.speed; f.phase += 0.03f; f.x += sin(f.phase) * 0.5f + f.drift
            if (f.y - f.r > h) { f.y = -f.r; f.x = Random.nextFloat() * w }
            if (f.x < -10f) f.x = w + 10f
            if (f.x > w + 10f) f.x = -10f
        }
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        for (f in flakes) {
            paint.alpha = (150 + (f.r * 20).toInt()).coerceAtMost(255)
            canvas.drawCircle(f.x, f.y, f.r, paint)
        }
    }
    override fun onDetachedFromWindow() { super.onDetachedFromWindow(); handler.removeCallbacks(runnable) }
}
