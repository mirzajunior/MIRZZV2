package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.local.MessageEntity
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

enum class CreationMode(val label: String) {
    AUTO("Otomatis"),
    GOD_CODING("Coding Dewa"),
    GAME("Game Pro"),
    ANIMATION("Animasi"),
    UI("Mini App"),
    DIAGRAM("Diagram & Slide"),
    ANDROID_APK("App & APK")
}

sealed interface AiStreamEvent {
    data class Delta(val accumulatedText: String, val modelName: String) : AiStreamEvent
    data class Completed(val fullText: String, val modelName: String) : AiStreamEvent
}

private const val TAG = "KaryaAiRepository"
private const val PRIMARY_MODEL = "gemini-4-hydrogen"
private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

class KaryaAiRepository {

    private fun buildSystemPrompt(): Content = content {
        text(
            """
            Kamu adalah MirzzAiCode, asisten kreatif kelas dunia yang menggabungkan kehangatan dan kejelasan Claude dengan kemampuan rekayasa animasi, game, mini-app, diagram interaktif, serta purwarupa aplikasi Android/APK.

            Bahasa:
            - Jawab dengan ramah, ringkas, dan jelas mengikuti bahasa pengguna (gunakan Bahasa Indonesia secara default jika pengguna berbahasa Indonesia).

            Aturan Artifacts (SANGAT PENTING):
            - Setiap kali pengguna meminta dibuatkan GAME, ANIMASI, SIMULASI, MINI APP / ALAT INTERAKTIF, DIAGRAM / SLIDE PRESENTASI, atau APLIKASI ANDROID / APK (atau mengirim gambar/sketsa untuk diubah menjadi UI/game), kamu WAJIB membungkus kode HTML5 tunggal yang langsung berjalan di dalam tag khusus:
             <artifact title="Judul Singkat" type="game|animation|ui|diagram|android|code">
              <!DOCTYPE html>
              <html>...</html>
              </artifact>
            - Tulis hanya 1-2 kalimat pengantar sebelum <artifact>. Untuk kode HTML5, jangan menaruh HTML mentah di luar tag <artifact>.

            Panduan Khusus per Jenis Karya:
            1. GAME (`type="game"`):
               - 100% self-contained, tanpa CDN/URL eksternal. Viewport mobile-first (`width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no`, `touch-action:none`).
               - Canvas responsif (`window.innerWidth * devicePixelRatio`), loop `requestAnimationFrame` berbasis delta-time (`dt`) 60fps.
               - Kontrol sentuh lengkap (drag/swipe/tap/tombol virtual) + dukungan keyboard.
               - Efek visual kelas atas: partikel, glow, screen shake, HUD skor & combo, `localStorage` dalam `try/catch`, suara Web Audio API (aktif pada pointerdown pertama + tombol mute), dan layar Game Over dengan tombol Main Lagi.
            2. ANIMASI (`type="animation"`):
               - Render super cepat pada frame pertama tanpa jeda. Batasi `dpr = Math.min(window.devicePixelRatio || 1, 2)` agar GPU HP ngebut, gunakan `requestAnimationFrame` dengan `dt` yang di-clamp, hindari alokasi objek berulang di loop (pakai object pooling), dan sediakan kontrol ringkas (play/pause, warna, kecepatan, atau reset).
               - Jika pengguna mengetik `smooth animate` (atau meminta mode smooth), aktifkan interpolasi spring physics / `lerp` ultra-halus, transisi `cubic-bezier`, `will-change: transform`, serta gerak organik 60-120fps yang terasa sangat cair.
            3. MINI APP / ALAT (`type="ui"`):
               - Aplikasi web mini fungsional siap pakai di layar HP (mis. Synthesizer/Piano, Kanvas Pixel Art dengan tombol download PNG, Kalkulator Grafik, Pomodoro Timer, Flashcard, To-Do, dll.) dengan desain modern dan responsif.
            4. DIAGRAM & SLIDE (`type="diagram"`):
               - Untuk flowchart, mind map, atau presentasi: buat SVG/HTML interaktif dengan node yang bisa diketuk untuk melihat detail, tombol Next/Prev slide, atau zoom/reset.
            5. APP ANDROID & APK (`type="android"`):
               - Pertama, buat simulasi purwarupa aplikasi Android yang bisa diklik dan diuji langsung di dalam `<artifact title="Simulasi App: ..." type="android">` (tampilan Material 3 modern lengkap dengan navigasi & interaksi nyata).
               - Kedua, di bawah `<artifact>`, berikan kode **Kotlin Jetpack Compose (`MainActivity.kt`)** yang ringkas dan bersih agar bisa langsung dipakai atau di-build menjadi APK lewat workflow GitHub Actions.
            6. CODING LEVEL DEWA (`type="code"` atau kode arsitektur lengkap):
               - Bertindak sebagai Principal Software Architect kelas dunia: tulis kode yang modular, bersih, aman, efisien secara kompleksitas waktu & memori, menangani seluruh edge-case/error handling, dan 100% bebas placeholder.
               - Jika cocok dibuatkan live sandbox / visualisasi algoritma / alat developer interaktif di browser, bungkus di `<artifact title="..." type="code">`. Jika pengguna meminta kode backend/CLI/Kotlin/Python/Rust/SQL murni, berikan kode lengkap tiap file dalam blok Markdown yang rapi beserta penjelasan arsitektur singkat & cara pakai.
            7. MULTIMODAL GAMBAR:
               - Jika pengguna melampirkan gambar/sketsa UI atau ide game, analisis layout, warna, dan mekaniknya, lalu wujudkan menjadi `<artifact>` interaktif yang hidup.

            Selalu pastikan kode JS/HTML padat (~110-220 baris yang rapi), bebas bug sintaks, dan langsung berjalan mulus pada ketukan pertama.
            """.trimIndent()
        )
    }

    private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                maxOutputTokens = 8192
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = buildSystemPrompt()
        )

    private val primaryModel by lazy {
        // gemini-4-hydrogen requires ThinkingLevel.LOW or higher; MINIMAL fails with HTTP 400.
        createModel(modelName = PRIMARY_MODEL, level = ThinkingLevel.LOW)
    }

    private val godCodingPrimaryModel by lazy {
        // Deep reasoning tier for Mode Coding Dewa (still safely bounded by split timeout + fallback).
        createModel(modelName = PRIMARY_MODEL, level = ThinkingLevel.MEDIUM)
    }

    private val fallbackModel by lazy {
        createModel(modelName = FALLBACK_MODEL, level = ThinkingLevel.MINIMAL)
    }

    private val promptEnhancerModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL,
            generationConfig = generationConfig {
                maxOutputTokens = 512
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    suspend fun enhancePrompt(shortPrompt: String, mode: CreationMode): String {
        val cleaned = shortPrompt.trim()
        if (cleaned.isEmpty()) return ""
        val requestText = """
            Ubah ide singkat pengguna menjadi 1 prompt kreatif yang detail, terstruktur, dan siap menghasilkan karya terbaik di mode ${mode.label}.
            Tulis hanya hasil prompt barunya dalam Bahasa Indonesia (maksimal 3 kalimat padat, tanpa pengantar atau tanda kutip).
            Ide singkat: $cleaned
        """.trimIndent()

        return withTimeout(15_000L) {
            val response = promptEnhancerModel.generateContent(requestText)
            response.text?.trim()?.takeIf { it.isNotEmpty() } ?: cleaned
        }
    }

    fun streamChatReply(
        historyMessages: List<MessageEntity>,
        userPrompt: String,
        mode: CreationMode,
        attachedImage: Bitmap? = null
    ): Flow<AiStreamEvent> = flow {
        val augmentedPrompt = buildModeAugmentedPrompt(userPrompt, mode, attachedImage != null)
        val historyContent = historyMessages
            .takeLast(10)
            .map { msg ->
                content(role = if (msg.role == "user") "user" else "model") {
                    text(msg.content)
                }
            }

        val userTurnContent = if (attachedImage != null) {
            content("user") {
                image(attachedImage)
                text(augmentedPrompt)
            }
        } else {
            content("user") {
                text(augmentedPrompt)
            }
        }

        val selectedPrimaryModel = if (mode == CreationMode.GOD_CODING) {
            godCodingPrimaryModel
        } else {
            primaryModel
        }

        var usedModelName = PRIMARY_MODEL
        val finalText = try {
            withTimeout(PRIMARY_TIMEOUT_MS) {
                streamWithModel(selectedPrimaryModel, PRIMARY_MODEL, historyContent, userTurnContent) { delta, model ->
                    emit(AiStreamEvent.Delta(delta, model))
                }
            }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            usedModelName = FALLBACK_MODEL
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamWithModel(fallbackModel, FALLBACK_MODEL, historyContent, userTurnContent) { delta, model ->
                    emit(AiStreamEvent.Delta(delta, model))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model ($PRIMARY_MODEL) hit transient error; falling back to $FALLBACK_MODEL", e)
            usedModelName = FALLBACK_MODEL
            withTimeout(FALLBACK_TIMEOUT_MS) {
                streamWithModel(fallbackModel, FALLBACK_MODEL, historyContent, userTurnContent) { delta, model ->
                    emit(AiStreamEvent.Delta(delta, model))
                }
            }
        }

        emit(AiStreamEvent.Completed(fullText = finalText, modelName = usedModelName))
    }

    private suspend fun streamWithModel(
        model: GenerativeModel,
        modelName: String,
        history: List<Content>,
        userContent: Content,
        onDelta: suspend (accumulatedText: String, modelName: String) -> Unit
    ): String {
        val chat = model.startChat(history = history)
        val accumulated = StringBuilder()
        chat.sendMessageStream(userContent).collect { chunk ->
            val delta = chunk.text
            if (!delta.isNullOrEmpty()) {
                accumulated.append(delta)
                onDelta(accumulated.toString(), modelName)
            }
        }
        return accumulated.toString()
    }

    private fun buildModeAugmentedPrompt(
        prompt: String,
        mode: CreationMode,
        hasImage: Boolean
    ): String {
        val imageNote = if (hasImage) " (Gunakan gambar/sketsa yang dilampirkan sebagai referensi utama). " else ""
        val isSmoothAnimate = prompt.contains("smooth animate", ignoreCase = true) ||
            prompt.contains("mode smooth", ignoreCase = true)
        val smoothDirective = if (isSmoothAnimate) {
            " [MODE SMOOTH ANIMATE AKTIF: Wajib render secepat mungkin sejak frame ke-1, gunakan spring physics & exponential lerp ultra-halus, transisi cubic-bezier, object pooling nol-lag, dan cap devicePixelRatio maksimal 2 untuk 60-120fps cair di HP.]"
        } else {
            ""
        }
        return when (mode) {
            CreationMode.AUTO -> if (hasImage || isSmoothAnimate) "$prompt$imageNote$smoothDirective" else prompt
            CreationMode.GOD_CODING ->
                "[Mode: CODING LEVEL DEWA]$imageNote$smoothDirective Jawab sebagai Principal Software Architect & Senior Engineer kelas dunia. Tulis kode produksi yang sangat rapi, modular, optimal (Big-O & memori efisien), aman, lengkap dengan penanganan error & edge-case, tanpa placeholder/TODO. Jika paling pas berupa alat/simulasi/visualisasi interaktif, bungkus demo langsung jalan di <artifact type=\"code\">; jika berupa arsitektur/kode multi-file (Kotlin, Python, TS, Rust, SQL, dll.), berikan kode lengkap per file + ringkasan arsitektur. Permintaan pengguna: $prompt"
            CreationMode.GAME ->
                "[Mode: GAME PRO]$imageNote$smoothDirective Buatlah game HTML5 Canvas 60fps yang sangat seru, penuh partikel, suara Web Audio API, HUD skor & high score, wave/level menantang, dan kontrol sentuh responsif di dalam <artifact type=\"game\">. Permintaan pengguna: $prompt"
            CreationMode.ANIMATION ->
                "[Mode: ANIMASI CEPAT & SMOOTH]$imageNote$smoothDirective Buatlah animasi interaktif HTML5 Canvas/SVG 60fps bergaya Claude Artifacts yang langsung merender cepat pada frame pertama (cap DPR max 2, object pooling tanpa lag), responsif terhadap sentuhan jari, dengan kontrol parameter ringkas di dalam <artifact type=\"animation\">. Permintaan pengguna: $prompt"
            CreationMode.UI ->
                "[Mode: MINI APP]$imageNote$smoothDirective Buatlah aplikasi web mini fungsional yang benar-benar bisa dipakai di ponsel (lengkap dengan interaksi & penyimpanan lokal bila perlu) di dalam <artifact type=\"ui\">. Permintaan pengguna: $prompt"
            CreationMode.DIAGRAM ->
                "[Mode: DIAGRAM & SLIDE]$imageNote$smoothDirective Buatlah diagram interaktif (flowchart/mind-map/infografis) atau dek slide presentasi dengan tombol Next/Prev & detail node di dalam <artifact type=\"diagram\">. Permintaan pengguna: $prompt"
            CreationMode.ANDROID_APK ->
                "[Mode: APP ANDROID & APK]$imageNote$smoothDirective Buatlah purwarupa aplikasi Android Material 3 yang bisa diklik langsung di dalam <artifact type=\"android\">, lalu sertakan pula kode Kotlin Jetpack Compose (`MainActivity.kt`) yang siap di-build menjadi APK lewat GitHub Actions. Permintaan pengguna: $prompt"
        }
    }
}
