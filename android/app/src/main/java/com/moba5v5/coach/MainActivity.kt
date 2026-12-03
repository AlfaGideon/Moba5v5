package com.moba5v5.coach

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.moba5v5.coach.data.DataRepository
import com.moba5v5.coach.overlay.OverlayService
import com.moba5v5.coach.update.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val selectedLanes = linkedSetOf("gold")
    private var generalist = false
    private val laneButtons = ArrayList<Button>()
    private val reqCapture = 1001
    private lateinit var updater: Updater

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        buildLanes()

        updater = Updater(this)
        findViewById<Button>(R.id.startBtn).setOnClickListener { startCoach() }
        findViewById<Button>(R.id.stopBtn).setOnClickListener {
            stopService(Intent(this, OverlayService::class.java))
            findViewById<TextView>(R.id.statusText).text = "COACH остановлен"
        }
        findViewById<Button>(R.id.updateBtn).setOnClickListener { updater.check(manual = true) }
        findViewById<Button>(R.id.sendCodeBtn).setOnClickListener { sendCode() }
        findViewById<Button>(R.id.loginBtn).setOnClickListener { login() }
        findViewById<Button>(R.id.dashBtn).setOnClickListener { loadDashboard() }
        findViewById<Button>(R.id.generalistBtn).setOnClickListener {
            generalist = !generalist
            highlightLanes()
        }
        findViewById<EditText>(R.id.ownedSearch).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { renderOwned(s?.toString() ?: "") }
            override fun afterTextChanged(s: Editable?) {}
        })

        val app = application as CoachApp
        if (app.account.connected) {
            findViewById<TextView>(R.id.accStatus).text = "Аккаунт подключён"
            findViewById<Button>(R.id.dashBtn).visibility = View.VISIBLE
        }
        renderOwned("")
        scope.launch { app.repo.refreshLive(); renderOwned(findViewById<EditText>(R.id.ownedSearch).text.toString()) }
        // Тихая проверка OTA при запуске: предложит обновление только если есть новее.
        updater.check(manual = false)
    }

    // ---- Мульти-роли + генералист ----
    private fun buildLanes() {
        val row = findViewById<LinearLayout>(R.id.laneRow)
        val lanes = listOf("exp" to "EXP", "gold" to "Gold", "mid" to "Mid", "jungle" to "Лес", "roam" to "Роум")
        for ((id, label) in lanes) {
            val b = Button(this)
            b.text = label; b.textSize = 12f
            b.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = 6 }
            b.setOnClickListener {
                generalist = false
                if (!selectedLanes.remove(id)) selectedLanes.add(id)
                if (selectedLanes.isEmpty()) selectedLanes.add(id)
                highlightLanes()
            }
            row.addView(b); laneButtons.add(b)
        }
        highlightLanes()
    }

    private fun highlightLanes() {
        val ids = listOf("exp", "gold", "mid", "jungle", "roam")
        laneButtons.forEachIndexed { i, b ->
            val active = !generalist && ids[i] in selectedLanes
            b.setBackgroundResource(if (active) R.drawable.bg_button else R.drawable.bg_chip)
            b.setTextColor(if (active) 0xFF1A1405.toInt() else getColor(R.color.coach_txt))
        }
        val g = findViewById<Button>(R.id.generalistBtn)
        g.setBackgroundResource(if (generalist) R.drawable.bg_button else R.drawable.bg_chip)
        g.setTextColor(if (generalist) 0xFF1A1405.toInt() else getColor(R.color.coach_txt))
    }

    private fun lanesForIntent(): ArrayList<String> =
        if (generalist) arrayListOf("all") else ArrayList(selectedLanes)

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
                .putStringArrayListExtra("lanes", lanesForIntent())
                .putExtra("ownedOnly", findViewById<CheckBox>(R.id.ownedOnly).isChecked)
                .putExtra("hero", hero)
                .putExtra("resultCode", resultCode)
                .putExtra("resultData", data)
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i) else startService(i)
            findViewById<TextView>(R.id.statusText).text = "COACH запущен поверх игры. Сверни приложение и открой MLBB."
        } else {
            findViewById<TextView>(R.id.statusText).text = getString(R.string.capture_perm)
        }
    }

    // ---- Аккаунт ----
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
                findViewById<Button>(R.id.dashBtn).visibility = View.VISIBLE
                try {
                    val sids = app.account.season(); val sid = sids.lastOrNull() ?: sids.firstOrNull()
                    if (sid != null) {
                        app.pool = app.account.frequentHeroes(sid)
                        app.account.seedOwnedFromPool(app.pool)
                        renderOwned(findViewById<EditText>(R.id.ownedSearch).text.toString())
                    }
                } catch (_: Exception) {}
            } else status.text = "Ошибка входа. Проверь код."
        }
    }

    // ---- Купленные герои: ручные отметки (API покупок не отдаёт) ----
    private fun renderOwned(query: String) {
        val app = application as CoachApp
        val list = findViewById<LinearLayout>(R.id.ownedList)
        list.removeAllViews()
        val owned = app.account.ownedIds() ?: emptySet()
        val q = DataRepository.norm(query)
        val heroes = app.repo.catalog.filter { q.isEmpty() || DataRepository.norm(it.ru).contains(q) || DataRepository.norm(it.name).contains(q) }.take(12)
        val count = TextView(this)
        count.text = "Отмечено купленными: ${owned.size}"
        count.setTextColor(getColor(R.color.coach_mut)); count.textSize = 11f
        list.addView(count)
        for (h in heroes) {
            val b = Button(this)
            val isOwned = h.id in owned
            b.text = "${if (isOwned) "✓ " else ""}${h.ru.ifEmpty { h.name }}"
            b.textSize = 12f
            b.setBackgroundResource(if (isOwned) R.drawable.bg_button else R.drawable.bg_chip)
            b.setTextColor(if (isOwned) 0xFF1A1405.toInt() else getColor(R.color.coach_txt))
            b.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = 4 }
            b.setOnClickListener { app.account.toggleOwned(h.id); renderOwned(query) }
            list.addView(b)
        }
    }

    // ---- Дашборд: ВСЕ параметры, которые отдаёт API аккаунта ----
    private fun loadDashboard() {
        val app = application as CoachApp
        val c = findViewById<LinearLayout>(R.id.dashContainer)
        c.removeAllViews()
        section(c, "Загружаю все данные аккаунта…")
        scope.launch {
            val d = app.account.dashboard()
            c.removeAllViews()

            section(c, "Профиль")
            jsonObj(c, d.info)

            section(c, "Статистика (все поля)")
            jsonObj(c, d.stats)

            section(c, "Сезоны")
            kv(c, "Текущий sid", d.sid?.toString() ?: "—")
            kv(c, "Все sids", d.sids.joinToString(", "))

            section(c, "Частые герои")
            val freq = d.frequent?.optJSONArray("result")
            if (freq != null) for (i in 0 until freq.length()) {
                val o = freq.getJSONObject(i)
                val name = o.optJSONObject("hid_e")?.optString("n") ?: "герой ${o.opt("hid")}"
                val tc = o.optInt("tc", 0); val wc = o.optInt("wc", 0)
                val wr = if (tc > 0) " · WR ${Math.round(wc * 100.0 / tc)}%" else ""
                kv(c, name, "$tc матчей · $wc побед$wr")
                val extra = listOf("bs", "mr", "mrp", "p").mapNotNull { k -> if (o.has(k)) "$k=${o.opt(k)}" else null }.joinToString(" · ")
                if (extra.isNotEmpty()) kv(c, "  детали", extra)
            }
            rawBlock(c, d.frequent)

            section(c, "Последние матчи (нажми — детали)")
            val matches = d.matches?.optJSONArray("result")
            if (matches != null) for (i in 0 until matches.length()) {
                val o = matches.getJSONObject(i)
                val name = o.optJSONObject("hid_e")?.optString("n") ?: "герой ${o.opt("hid")}"
                val win = o.optInt("res", 0) == 1
                val mvp = if (o.optInt("mvp", 0) == 1) " · MVP" else ""
                val ts = o.optLong("ts", 0)
                val date = if (ts > 0) SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()).format(Date(ts * 1000)) else ""
                val row = TextView(this@MainActivity)
                row.text = "${if (win) "🏆" else "💀"} $name — ${o.opt("k")}/${o.opt("d")}/${o.opt("a")}$mvp  $date"
                row.setTextColor(getColor(if (win) R.color.coach_good else R.color.coach_bad))
                row.textSize = 13f; row.setPadding(0, 8, 0, 8)
                val bid = o.opt("bid")?.toString()
                if (bid != null) row.setOnClickListener { showMatchDetails(c, bid, row) }
                c.addView(row)
            }
            rawBlock(c, d.matches)

            section(c, "Друзья")
            val fr = d.friends
            if (fr != null) {
                kv(c, "bfs / wfs", "${fr.opt("bfs")} / ${fr.opt("wfs")}")
                val fs = fr.optJSONArray("fs")
                if (fs != null) for (i in 0 until fs.length()) {
                    val o = fs.getJSONObject(i); val f = o.optJSONObject("f")
                    kv(c, f?.optString("n") ?: "друг", "id ${f?.opt("rid")}:${f?.opt("zid")} · cl=${o.opt("cl")} · l=${o.opt("l")} · tbc=${o.opt("tbc")} · twc=${o.opt("twc")}")
                }
            }
            rawBlock(c, d.friends)

            section(c, "Приватность")
            jsonObj(c, d.privacy)
        }
    }

    private fun showMatchDetails(c: LinearLayout, bid: String, anchor: TextView) {
        val app = application as CoachApp
        anchor.text = "${anchor.text}  (загружаю детали…)"
        scope.launch {
            val players = app.account.matchDetails(bid)
            val box = LinearLayout(this@MainActivity)
            box.orientation = LinearLayout.VERTICAL
            box.setBackgroundResource(R.drawable.bg_card)
            box.setPadding(16, 12, 16, 12)
            if (players == null) {
                val t = TextView(this@MainActivity); t.text = "Детали недоступны"; t.setTextColor(getColor(R.color.coach_mut)); t.textSize = 11f
                box.addView(t)
            } else {
                for (i in 0 until players.length()) {
                    val p = players.getJSONObject(i)
                    val name = p.optJSONObject("hid_e")?.optString("n") ?: p.optString("rname")
                    val mvp = if (p.optInt("mvp", 0) == 1) " ★MVP" else ""
                    val t = TextView(this@MainActivity)
                    t.text = "$name — ${p.opt("k")}/${p.opt("d")}/${p.opt("a")}$mvp · s=${p.opt("s")} · tfr=${p.opt("tfr")}"
                    t.setTextColor(getColor(R.color.coach_txt)); t.textSize = 11f
                    box.addView(t)
                    val its = p.optJSONArray("its_e")
                    if (its != null) {
                        val items = (0 until its.length()).mapNotNull { its.optJSONObject(it)?.optString("n") }.joinToString(", ")
                        if (items.isNotEmpty()) {
                            val ti = TextView(this@MainActivity); ti.text = "  предметы: $items"
                            ti.setTextColor(getColor(R.color.coach_mut)); ti.textSize = 10f
                            box.addView(ti)
                        }
                    }
                }
                val raw = TextView(this@MainActivity)
                raw.text = players.toString(1)
                raw.setTextColor(getColor(R.color.coach_mut)); raw.textSize = 9f
                raw.typeface = Typeface.MONOSPACE
                box.addView(raw)
            }
            val idx = c.indexOfChild(anchor)
            c.addView(box, idx + 1)
            anchor.text = anchor.text.toString().replace("  (загружаю детали…)", "")
        }
    }

    // Хелперы рендера: секция, ключ-значение, все поля JSON, сырой JSON.
    private fun section(c: LinearLayout, title: String) {
        val t = TextView(this)
        t.text = title; t.setTextColor(getColor(R.color.coach_gold2)); t.textSize = 14f
        t.setPadding(0, 22, 0, 6)
        c.addView(t)
    }
    private fun kv(c: LinearLayout, key: String, value: String) {
        val t = TextView(this)
        t.text = "$key: $value"
        t.setTextColor(getColor(R.color.coach_txt)); t.textSize = 12f
        t.setPadding(0, 4, 0, 4)
        c.addView(t)
    }
    private fun jsonObj(c: LinearLayout, o: JSONObject?) {
        if (o == null) { kv(c, "статус", "недоступно"); return }
        for (k in o.keys()) {
            val v = o.opt(k)
            if (v is JSONObject || v is JSONArray) kv(c, k, v.toString()) else kv(c, k, v?.toString() ?: "—")
        }
        rawBlock(c, o)
    }
    private fun rawBlock(c: LinearLayout, o: JSONObject?) {
        if (o == null) return
        val btn = Button(this)
        btn.text = "Показать сырой JSON"
        btn.textSize = 11f
        btn.setBackgroundResource(R.drawable.bg_chip)
        btn.setTextColor(getColor(R.color.coach_blue))
        val raw = TextView(this)
        raw.text = o.toString(2)
        raw.setTextColor(getColor(R.color.coach_mut)); raw.textSize = 9f
        raw.typeface = Typeface.MONOSPACE
        raw.visibility = View.GONE
        btn.setOnClickListener {
            raw.visibility = if (raw.visibility == View.GONE) View.VISIBLE else View.GONE
            btn.text = if (raw.visibility == View.GONE) "Показать сырой JSON" else "Скрыть сырой JSON"
        }
        c.addView(btn); c.addView(raw)
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        if (::updater.isInitialized) updater.close()
    }
}
