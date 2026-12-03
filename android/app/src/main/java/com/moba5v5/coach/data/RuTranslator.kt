package com.moba5v5.coach.data

import com.google.android.gms.tasks.Tasks
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

// Автоперевод английских текстов API на русский — ML Kit Translation, работает на устройстве.
// Порядок: словарь (точные русские названия) → кэш → машинный перевод.
// Модель EN→RU (~30 МБ) скачивается один раз, дальше перевод офлайн. Нет сети/модели — текст
// остаётся английским, приложение не падает.
object RuTranslator {
    private val cache = ConcurrentHashMap<String, String>()
    private val lock = Any()
    @Volatile private var translator: Translator? = null
    @Volatile private var ready = false

    private val latin = Regex("[A-Za-z]")
    private val cyrillic = Regex("[А-Яа-яЁё]")

    private fun client(): Translator = translator ?: synchronized(lock) {
        translator ?: Translation.getClient(
            TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.ENGLISH)
                .setTargetLanguage(TranslateLanguage.RUSSIAN)
                .build()
        ).also { translator = it }
    }

    // Скачивает модель при первой необходимости. Вызывается на фоне (IO).
    suspend fun ensureReady(): Boolean = withContext(Dispatchers.IO) {
        if (ready) return@withContext true
        try {
            Tasks.await(client().downloadModelIfNeeded(DownloadConditions.Builder().build()), 180, TimeUnit.SECONDS)
            ready = true
        } catch (e: Exception) {
            ready = false
        }
        ready
    }

    // Переводим только то, что английское (есть латиница и нет кириллицы).
    private fun needsTranslation(s: String) = latin.containsMatchIn(s) && !cyrillic.containsMatchIn(s)

    // Перевод произвольного текста (описания талантов и т.п.).
    suspend fun translate(text: String): String {
        if (text.isBlank() || !needsTranslation(text)) return text
        cache[text]?.let { return it }
        if (!ensureReady()) return text
        return withContext(Dispatchers.IO) {
            try {
                val out = Tasks.await(client().translate(text), 30, TimeUnit.SECONDS)
                cache[text] = out
                out
            } catch (e: Exception) {
                text
            }
        }
    }

    // Название (предмет, талант, эмблема, заклинание): словарь → машинный перевод.
    suspend fun name(text: String, dict: Map<String, String>): String {
        if (text.isEmpty()) return text
        RuNames.lookup(text, dict)?.let { return it }
        return translate(text)
    }

    suspend fun nameOrNull(text: String?, dict: Map<String, String>): String? =
        text?.let { name(it, dict) }

    fun close() {
        try { translator?.close() } catch (_: Exception) {}
        translator = null
        ready = false
    }
}
