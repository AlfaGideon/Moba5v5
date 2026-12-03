package com.moba5v5.coach.overlay

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.moba5v5.coach.CoachApp
import com.moba5v5.coach.R
import com.moba5v5.coach.analysis.IconMatcher
import com.moba5v5.coach.analysis.ScreenAnalyzer
import com.moba5v5.coach.capture.ScreenCaptureManager
import com.moba5v5.coach.data.GameState
import com.moba5v5.coach.data.Hero
import com.moba5v5.coach.data.Item
import com.moba5v5.coach.engine.CoachEngine
import com.moba5v5.coach.ui.ImageLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

// Плавающий виджет COACH поверх игры + авторежим анализа экрана.
// Авто: определяет экран (драфт/подготовка/матч/магазин), героя и купленные предметы,
// сам переключает вкладку и обновляет советы ~1 раз/сек. Иконки героев/предметов — визуально.
class OverlayService : Service() {
    private lateinit var wm: WindowManager
    private var bubble: View? = null
    private var panel: View? = null
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private var panelVisible = false
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var engine: CoachEngine
    private lateinit var matcher: IconMatcher
    private lateinit var analyzer: ScreenAnalyzer
    private var capture: ScreenCaptureManager? = null

    private var myLanes: List<String> = listOf("gold")
    private var ownedOnly = false
    private var myHeroName = ""
    private var myHeroId: String? = null
    private var tab = "draft"
    private var minute = 0
    private var phase = "unknown"
    private var loaded = false
    private var autoDetect = true
    private var lastAutoScreen = ""
    private var detectedScreen = "unknown"
    private var detectedEnemies: List<Hero> = emptyList()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val app = application as CoachApp
        engine = CoachEngine(app.repo)
        matcher = IconMatcher(this)
        analyzer = ScreenAnalyzer(matcher)
        addBubble()
        // Шаблоны иконок: сначала кэш, иначе строим в фоне после загрузки каталога.
        scope.launch(Dispatchers.IO) {
            if (!matcher.loadCached()) {
                app.repo.refreshLive()
                matcher.build(app.repo.catalog, app.repo.items.values, ImageLoader.get(this@OverlayService))
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotif()
        myLanes = intent?.getStringArrayListExtra("lanes")?.takeIf { it.isNotEmpty() }
            ?: listOf(intent?.getStringExtra("lane") ?: "gold")
        ownedOnly = intent?.getBooleanExtra("ownedOnly", false) ?: false
        myHeroName = intent?.getStringExtra("hero") ?: ""
        val resultCode = intent?.getIntExtra("resultCode", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val resultData = intent?.getParcelableExtra<Intent>("resultData")
        if (resultData != null && resultCode == Activity.RESULT_OK && capture == null) {
            try {
                val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                val projection = mpm.getMediaProjection(resultCode, resultData)
                capture = ScreenCaptureManager(this, projection) { bmp ->
                    analyzer.analyze(bmp) { a -> onScreen(a) }
                }.also { it.start() }
            } catch (_: Exception) {}
        }
        if (!loaded) { loaded = true; scope.launch { (application as CoachApp).repo.refreshLive(); renderTips() } }
        else renderTips()
        return START_NOT_STICKY
    }

    // Реакция на распознанный экран (~1/сек). Авто-переключение только при СМЕНЕ экрана,
    // чтобы не сбивать ручной выбор вкладки внутри одного экрана.
    private fun onScreen(a: ScreenAnalyzer.ScreenState) {
        minute = a.minute; phase = a.phase; detectedScreen = a.screen
        val app = application as CoachApp
        if (a.heroId != null) {
            myHeroId = a.heroId
            app.repo.byId(a.heroId)?.let { myHeroName = it.ru.ifEmpty { it.name } }
        }
        // Купленные предметы с экрана → исключаем из рекомендаций.
        if (a.boughtItems.isNotEmpty() && (a.screen == "ingame" || a.screen == "shop")) {
            app.bought = app.bought + a.boughtItems
        }
        if (autoDetect && a.screen != lastAutoScreen && a.screen != "unknown") {
            lastAutoScreen = a.screen
            tab = when (a.screen) {
                "prep" -> "prep"
                "draft" -> "draft"
                "shop" -> "build"
                "ingame" -> if (tab == "map") "map" else "build"
                else -> tab
            }
        }
        // Карта и сборка обновляются в реальном времени каждый кадр.
        if (tab == "map" || tab == "build" || autoDetect) renderTips()
    }

    private fun startForegroundNotif() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "coach"
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(NotificationChannel(channelId, getString(R.string.channel_name), NotificationManager.IMPORTANCE_LOW))
        }
        val notif: Notification = Notification.Builder(this, channelId)
            .setContentTitle(getString(R.string.notif_title))
            .setContentText(getString(R.string.notif_text))
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1, notif)
        }
    }

    private fun overlayType(): Int = if (Build.VERSION.SDK_INT >= 26) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else WindowManager.LayoutParams.TYPE_PHONE

    private fun addBubble() {
        bubble = LayoutInflater.from(this).inflate(R.layout.overlay_bubble, null)
        bubbleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 20; y = 300 }
        wm.addView(bubble, bubbleParams)
        bubble?.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f; private var downY = 0f; private var startX = 0; private var startY = 0; private var moved = false
            override fun onTouch(v: View, e: MotionEvent): Boolean {
                when (e.action) {
                    MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; startX = bubbleParams.x; startY = bubbleParams.y; moved = false }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (e.rawX - downX).toInt(); val dy = (e.rawY - downY).toInt()
                        if (abs(dx) + abs(dy) > 10) moved = true
                        bubbleParams.x = startX + dx; bubbleParams.y = startY + dy
                        wm.updateViewLayout(bubble, bubbleParams)
                    }
                    MotionEvent.ACTION_UP -> if (!moved) togglePanel()
                }
                return true
            }
        })
    }

    private fun togglePanel() {
        if (panelVisible) { panel?.let { wm.removeView(it) }; panel = null; panelVisible = false; return }
        val p = LayoutInflater.from(this).inflate(R.layout.overlay_panel, null)
        val pp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType(), WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START; x = 16; y = 160 }
        p.findViewById<Button>(R.id.panelClose).setOnClickListener { togglePanel() }
        p.findViewById<Button>(R.id.autoBtn).setOnClickListener {
            autoDetect = !autoDetect; lastAutoScreen = ""; renderTips()
        }
        p.findViewById<Button>(R.id.tabDraft).setOnClickListener { tab = "draft"; renderTips() }
        p.findViewById<Button>(R.id.tabBuild).setOnClickListener { tab = "build"; renderTips() }
        p.findViewById<Button>(R.id.tabPrep).setOnClickListener { tab = "prep"; renderTips() }
        p.findViewById<Button>(R.id.tabFun).setOnClickListener { tab = "fun"; renderTips() }
        p.findViewById<Button>(R.id.tabMap).setOnClickListener { tab = "map"; renderTips() }
        wm.addView(p, pp)
        panel = p; panelVisible = true
        renderTips()
    }

    private fun resolveHero(): Hero? {
        val repo = (application as CoachApp).repo
        return myHeroId?.let { repo.byId(it) }
            ?: repo.catalog.firstOrNull { it.ru.equals(myHeroName, true) || it.name.equals(myHeroName, true) }
    }

    private fun renderTips() {
        val container = panel?.findViewById<LinearLayout>(R.id.tipContainer) ?: return
        container.removeAllViews()
        val app = application as CoachApp
        val repo = app.repo
        panel?.findViewById<Button>(R.id.autoBtn)?.text = if (autoDetect) "Авто: ВКЛ" else "Авто: выкл"
        val heroLabel = resolveHero()?.let { it.ru.ifEmpty { it.name } } ?: "не определён"
        addTip(container, "Экран: $detectedScreen · герой: $heroLabel", "${if (repo.online) "LIVE" else "офлайн"} · ${repo.catalog.size} героев · фаза: $phase · ${minute} мин · иконки: ${if (matcher.ready) "готовы" else "загрузка"}", R.color.coach_mut)
        when (tab) {
            "draft" -> {
                val laneLabel = if (myLanes.contains("all")) "все роли (генералист)" else myLanes.joinToString("+")
                val bans = engine.banSuggestions(myLanes).take(4)
                addTip(container, "Баны под роли: $laneLabel", "", R.color.coach_gold2)
                bans.forEach { addHeroTip(container, it.hero, "⛔ ${it.hero.ru.ifEmpty { it.hero.name }}", it.reasons.joinToString("; ")) }
                scope.launch {
                    val owned = app.account.ownedIds()
                    val picks = engine.counterSuggestions(myLanes, detectedEnemies, emptyList(), emptyMap(), app.pool, owned, ownedOnly)
                    picks.take(4).forEach {
                        val mark = if (!it.owned) " 🔒" else ""
                        addHeroTip(container, it.hero, "★ ${it.hero.ru.ifEmpty { it.hero.name }}$mark", it.reasons.joinToString("; "))
                    }
                }
            }
            "build" -> {
                val hero = resolveHero()
                if (hero == null) { addTip(container, "Сборка", "Открой экран героя/подготовки в игре — COACH считает героя сам. Или укажи в приложении.", R.color.coach_mut); return }
                scope.launch {
                    val lane = hero.lanes.firstOrNull() ?: myLanes.firstOrNull() ?: "gold"
                    val builds = repo.builds(hero.id, lane)
                    val res = engine.solveBuild(hero, detectedEnemies, GameState(minute = if (minute > 0) minute else 10), builds, app.bought.toList())
                    addTip(container, "Сборка: ${hero.ru.ifEmpty { hero.name }} — из параметров героя", "", R.color.coach_gold2)
                    if (res.bought.isNotEmpty()) {
                        addTip(container, "Куплено (нажми — вернуть)", "", R.color.coach_good)
                        res.bought.forEach { e -> addItemTip(container, e.item, "✓ ${e.item?.ru ?: e.item?.name ?: "—"}", "") { app.toggleBought(e.item!!.id); renderTips() } }
                    }
                    addTip(container, "Докупить (нажми — отметить купленным)", "", R.color.coach_gold2)
                    res.items.forEachIndexed { i, e -> addItemTip(container, e.item, "${i + 1}. ${e.item?.ru ?: e.item?.name ?: "—"}", e.reason) { e.item?.let { app.toggleBought(it.id); renderTips() } } }
                    if (res.spell != null) addTip(container, "Заклинание", res.spell, R.color.coach_mut)
                    res.reference?.let { ref ->
                        addTip(container, "Справка: топ-сборка (WR ${"%.0f".format(ref.win * 100)}%) — не рекомендация", "", R.color.coach_mut)
                    }
                }
            }
            "prep" -> {
                val hero = resolveHero()
                if (hero == null) { addTip(container, "Подготовка", "Открой экран подготовки героя в игре — COACH считает героя и даст эмблему/таланты/заклинание.", R.color.coach_mut); return }
                scope.launch {
                    val p = engine.prep(hero.id)
                    if (p == null) { addTip(container, "Подготовка", "Герой не найден.", R.color.coach_mut); return@launch }
                    addHeroTip(container, hero, "Подготовка: ${hero.ru.ifEmpty { hero.name }}", "ядро из параметров героя")
                    if (p.emblem != null) addTip(container, "Эмблема", p.emblem, R.color.coach_txt)
                    if (p.talents.isNotEmpty()) addTip(container, "Таланты", p.talents.joinToString(" · "), R.color.coach_txt)
                    if (p.spell != null) addTip(container, "Заклинание", p.spell, R.color.coach_txt)
                    p.items.forEachIndexed { i, it -> addItemTip(container, it, "ядро ${i + 1}: ${it.ru.ifEmpty { it.name }}", "") }
                }
            }
            "fun" -> {
                val hero = resolveHero()
                if (hero == null) { addTip(container, "Фан", "Открой экран героя в игре — COACH считает офф-роли из его кита.", R.color.coach_mut); return }
                val builds = engine.funBuilds(hero.id, detectedEnemies, GameState(minute = if (minute > 0) minute else 10))
                if (builds.isEmpty()) { addTip(container, "Фан", "Кит героя не позволяет офф-роли.", R.color.coach_mut); return }
                for (b in builds.take(2)) {
                    addTip(container, "${b.emoji} ${b.title} ${"★".repeat(b.funRating)}", b.desc, R.color.coach_gold2)
                    addTip(container, "Когда зайдёт", "${b.viability} Против: ${b.against}.", R.color.coach_mut)
                    b.items.forEach { fi -> addItemTip(container, fi.item, fi.item.ru.ifEmpty { fi.item.name }, fi.reason) }
                    addTip(container, "Заклинание", b.spell, R.color.coach_mut)
                }
            }
            "map" -> {
                addTip(container, "Макро-подсказки (реальное время, ${minute} мин)", "", R.color.coach_gold2)
                macroTips(minute).forEach { addTip(container, it.first, it.second, R.color.coach_txt) }
            }
        }
    }

    private fun macroTips(min: Int): List<Pair<String, String>> = buildList {
        if (min < 2) add("Черепаха" to "Появится в 2:00 — подготовь ротацию и вижн реки.")
        if (min in 2..7) add("Черепаха активна" to "Контести или трейди объект; не отдавай бесплатно.")
        if (min >= 8) add("Лорд" to "Доступен с 8:00 — контроль реки и вижн перед файтом.")
        if (min >= 12) add("Эволюционировавший Лорд" to "Группируйтесь, не деритесь поодиночке.")
        add("Минимап" to "Враги пропали с карты = возможный ганг. Отходи под башню.")
        add("Ротация" to "После пуша линии смещайся к объекту или на помощь союзнику.")
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun addTip(container: LinearLayout, title: String, body: String, colorRes: Int) {
        val tv = TextView(this)
        tv.text = if (body.isEmpty()) title else "$title\n$body"
        tv.setTextColor(getColor(colorRes))
        tv.textSize = 12f
        tv.setPadding(0, 6, 0, 6)
        container.addView(tv)
    }

    // Совет с иконкой предмета (визуальное узнавание) + клик для отметки «куплено».
    private fun addItemTip(container: LinearLayout, item: Item?, title: String, reason: String, onClick: (() -> Unit)? = null) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, 5, 0, 5)
        val iv = ImageView(this)
        iv.layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8) }
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        ImageLoader.get(this).load(item?.icon, iv)
        val tv = TextView(this)
        tv.text = if (reason.isEmpty()) title else "$title\n$reason"
        tv.setTextColor(getColor(R.color.coach_txt)); tv.textSize = 12f
        tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(iv); row.addView(tv)
        if (onClick != null) row.setOnClickListener { onClick() }
        container.addView(row)
    }

    // Совет с портретом героя.
    private fun addHeroTip(container: LinearLayout, hero: Hero, title: String, reason: String) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL; row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(0, 5, 0, 5)
        val iv = ImageView(this)
        iv.layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(8) }
        iv.scaleType = ImageView.ScaleType.CENTER_CROP
        ImageLoader.get(this).load(hero.head, iv)
        val tv = TextView(this)
        tv.text = if (reason.isEmpty()) title else "$title\n$reason"
        tv.setTextColor(getColor(R.color.coach_txt)); tv.textSize = 12f
        tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        row.addView(iv); row.addView(tv)
        container.addView(row)
    }

    override fun onDestroy() {
        super.onDestroy()
        capture?.stop()
        scope.cancel()
        try { bubble?.let { wm.removeView(it) }; panel?.let { wm.removeView(it) } } catch (_: Exception) {}
    }
}
