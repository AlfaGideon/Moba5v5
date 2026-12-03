package com.moba5v5.coach

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.moba5v5.coach.overlay.OverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var selectedLane = "gold"
    private val laneButtons = ArrayList<Button>()
    private val reqCapture = 1001

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        buildLanes()

        findViewById<Button>(R.id.startBtn).setOnClickListener { startCoach() }
        findViewById<Button>(R.id.stopBtn).setOnClickListener {
            stopService(Intent(this, OverlayService::class.java))
            findViewById<TextView>(R.id.statusText).text = "COACH остановлен"
        }
        findViewById<Button>(R.id.sendCodeBtn).setOnClickListener { sendCode() }
        findViewById<Button>(R.id.loginBtn).setOnClickListener { login() }

        if ((application as CoachApp).account.connected) {
            findViewById<TextView>(R.id.accStatus).text = "Аккаунт подключён"
        }
    }

    private fun buildLanes() {
        val row = findViewById<LinearLayout>(R.id.laneRow)
        val lanes = listOf("exp" to "EXP", "gold" to "Gold", "mid" to "Mid", "jungle" to "Лес", "roam" to "Роум")
        for ((id, label) in lanes) {
            val b = Button(this)
            b.text = label; b.textSize = 12f
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6 }
            b.setOnClickListener { selectedLane = id; highlightLanes() }
            row.addView(b); laneButtons.add(b)
        }
        highlightLanes()
    }

    private fun highlightLanes() {
        val ids = listOf("exp", "gold", "mid", "jungle", "roam")
        laneButtons.forEachIndexed { i, b ->
            val active = ids[i] == selectedLane
            b.setBackgroundResource(if (active) R.drawable.bg_button else R.drawable.bg_chip)
            b.setTextColor(if (active) 0xFF1A1405.toInt() else getColor(R.color.coach_txt))
        }
    }

    private fun startCoach() {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, R.string.overlay_perm, Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 2)
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mpm.createScreenCaptureIntent(), reqCapture)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == reqCapture && resultCode == RESULT_OK && data != null) {
            val hero = findViewById<EditText>(R.id.myHero).text.toString()
            val i = Intent(this, OverlayService::class.java)
                .putExtra("lane", selectedLane)
                .putExtra("hero", hero)
                .putExtra("resultCode", resultCode)
                .putExtra("resultData", data)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            findViewById<TextView>(R.id.statusText).text = "COACH запущен поверх игры. Сверни приложение и открой MLBB."
        } else {
            findViewById<TextView>(R.id.statusText).text = getString(R.string.capture_perm)
        }
    }

    private fun sendCode() {
        val app = application as CoachApp
        val role = findViewById<EditText>(R.id.roleId).text.toString().toLongOrNull()
        val zone = findViewById<EditText>(R.id.zoneId).text.toString().toLongOrNull()
        val status = findViewById<TextView>(R.id.accStatus)
        if (role == null || zone == null) { status.text = "Введи Game ID и Server ID"; return }
        status.text = "Отправляю код…"
        scope.launch {
            val ok = app.account.sendCode(role, zone)
            if (ok) {
                findViewById<EditText>(R.id.vc).visibility = View.VISIBLE
                findViewById<Button>(R.id.loginBtn).visibility = View.VISIBLE
                status.text = "Код отправлен во внутриигровую почту (5 минут)"
            } else status.text = "Не удалось отправить код. Проверь ID."
        }
    }

    private fun login() {
        val app = application as CoachApp
        val role = findViewById<EditText>(R.id.roleId).text.toString().toLongOrNull()
        val zone = findViewById<EditText>(R.id.zoneId).text.toString().toLongOrNull()
        val vc = findViewById<EditText>(R.id.vc).text.toString().toLongOrNull()
        val status = findViewById<TextView>(R.id.accStatus)
        if (role == null || zone == null || vc == null) { status.text = "Введи ID и код"; return }
        status.text = "Вхожу…"
        scope.launch {
            val ok = app.account.login(role, zone, vc)
            if (ok) {
                val info = app.account.info()
                val name = info?.optString("name") ?: "Игрок"
                val rank = info?.optInt("rank_level") ?: 0
                status.text = "Подключён: $name (ранг $rank). Рекомендации персонализированы."
                try {
                    val sids = app.account.season(); val sid = sids.lastOrNull() ?: sids.firstOrNull()
                    if (sid != null) app.pool = app.account.frequentHeroes(sid)
                } catch (_: Exception) {}
            } else status.text = "Ошибка входа. Проверь код."
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}
