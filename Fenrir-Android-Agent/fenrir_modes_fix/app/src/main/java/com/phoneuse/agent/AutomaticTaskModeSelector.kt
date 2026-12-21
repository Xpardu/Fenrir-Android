package com.phoneuse.agent

import java.util.Locale

/**
 * Selects a work mode per request when the user has not pinned one in settings.
 * A task-specific match becomes the single active mode for that run. For ordinary conversation,
 * the saved personality mode remains active as the fallback.
 */
object AutomaticTaskModeSelector {
    data class Selection(
        val personality: PersonalityMode,
        val taskMode: TaskMode,
        val selectedAutomatically: Boolean,
    )

    /** A task-specific mode replaces the saved persona for this run, so only one of the 15 modes is active. */
    fun select(request: String, fallbackPersonality: PersonalityMode): Selection {
        val taskMode = selectTaskMode(request)
        if (taskMode != TaskMode.AUTO) {
            return Selection(PersonalityMode.NORMAL, taskMode, selectedAutomatically = true)
        }
        val personality = selectPersonalityMode(request) ?: fallbackPersonality
        return Selection(personality, TaskMode.AUTO, selectedAutomatically = personality != fallbackPersonality)
    }

    private fun selectPersonalityMode(request: String): PersonalityMode? {
        val text = normalize(request)
        return when {
            matches(text, "dark fenrir", "alaycı cevap", "alayci cevap", "sert yorumla", "roast et") -> PersonalityMode.DARK_FENRIR
            matches(text, "taktik plan", "operasyon planı", "operasyon plani", "görev planı", "gorev plani", "acil durum planı", "acil durum plani") -> PersonalityMode.TACTICAL
            matches(text, "stratejik analiz", "uzun vadeli strateji", "senaryo analizi", "karmaşık karar analizi", "karmasik karar analizi") -> PersonalityMode.ULTRON
            matches(text, "günümü planla", "gunumu planla", "takvimimi düzenle", "takvimimi duzenle", "randevularımı düzenle", "randevularimi duzenle") -> PersonalityMode.JARVIS
            else -> null
        }
    }

    fun selectTaskMode(request: String): TaskMode {
        val text = normalize(request)
        if (text.isBlank()) return TaskMode.AUTO

        // Specific/safety-sensitive intents take precedence over broad words such as "help" or "look".
        return when {
            matches(text, "gizlilik", "kişisel veri", "verilerimi", "mahrem", "anonim", "iznimi", "izinleri", "paylaşma", "gizle") -> TaskMode.PRIVACY
            matches(text, "siber güvenlik", "güvenlik açığı", "zafiyet", "pentest", "güvenlik testi", "zararlı yazılım", "firewall", "güvenlik duvarı", "tehdit modeli") -> TaskMode.CYBER_SECURITY
            matches(text, "kod", "programla", "yazılım", "derle", "compile", "debug", "hata ayıkla", "bug", "kotlin", "java", "rust", "gradle", "api geliştir", "fonksiyon yaz") -> TaskMode.DEVELOPER
            matches(text, "ekranı", "ekranda", "telefonda", "telefonumda", "uygulamayı aç", "uygulamayı kapat", "tıkla", "dokun", "kaydır", "ayarları aç", "mesaj gönder", "arama yap") -> TaskMode.SCREEN_CONTROL
            matches(text, "araştır", "araştırma", "kaynak bul", "kaynakları", "karşılaştır", "güncel bilgi", "incele", "internette bul", "derin araştır") -> TaskMode.RESEARCH
            matches(text, "öğret", "öğren", "ders", "adım adım anlat", "nasıl yapılır", "alıştırma", "konuyu açıkla") -> TaskMode.LEARNING
            matches(text, "mail yaz", "e-posta yaz", "metin yaz", "makale", "açıklama yaz", "düzenle", "yeniden yaz", "içerik üret", "hikaye yaz", "başlık bul") -> TaskMode.WRITING
            matches(text, "görsel", "resim oluştur", "fotoğraf", "çiz", "tasarla", "görsel üret", "image generation") -> TaskMode.VISUAL
            matches(text, "oyun", "oyuncu", "build öner", "karakter dizilimi", "boss", "rank kas", "fps", "oyun stratejisi") -> TaskMode.GAMER
            matches(text, "kısa cevap", "çok kısa", "hızlıca", "tek cümle", "özet geç", "sadece sonucu") -> TaskMode.FAST
            else -> TaskMode.AUTO
        }
    }

    private fun matches(text: String, vararg phrases: String): Boolean = phrases.any { phrase ->
        val normalizedPhrase = normalize(phrase)
        text.contains(normalizedPhrase)
    }

    private fun normalize(value: String): String = value
        .replace('İ', 'i')
        .replace('I', 'ı')
        .lowercase(Locale.ROOT)
        .replace('ı', 'i')
        .replace('ğ', 'g')
        .replace('ü', 'u')
        .replace('ş', 's')
        .replace('ö', 'o')
        .replace('ç', 'c')
        .replace(Regex("\\s+"), " ")
        .trim()
}

/** A conservative gate for automatic multi-agent planning; it never grants tools or permissions. */
object MultiAgentAutoPolicy {
    data class Decision(
        val useMultiAgent: Boolean,
        val reason: String,
        val maxAgents: Int = 1,
    )

    /**
     * Call after a planner has estimated independent workstreams. A positive decision is only permission
     * to ask the isolated multi-agent runtime to plan; it is not permission to execute risky device actions.
     */
    fun evaluate(
        request: String,
        independentWorkstreams: Int,
        hasIsolatedWorkspaceRuntime: Boolean,
    ): Decision {
        if (!hasIsolatedWorkspaceRuntime) return Decision(false, "isolated workspace runtime is unavailable")
        if (independentWorkstreams < MIN_PARALLEL_WORKSTREAMS) return Decision(false, "work is too small or sequential")
        if (independentWorkstreams > MultiAgentCoordinator.MAX_TASKS_PER_RUN) {
            return Decision(false, "workstream count exceeds the per-run safety limit")
        }
        val text = request.replace('İ', 'i').replace('I', 'ı').lowercase(Locale.ROOT)
        val largeTaskSignal = LARGE_TASK_SIGNALS.any { text.contains(it) }
        if (!largeTaskSignal && independentWorkstreams < 3) {
            return Decision(false, "not enough evidence that parallel work will help")
        }
        return Decision(
            useMultiAgent = true,
            reason = "independent workstreams can run in parallel with exclusive file ownership",
            maxAgents = minOf(MultiAgentCoordinator.DEFAULT_MAX_PARALLEL, independentWorkstreams),
        )
    }

    private const val MIN_PARALLEL_WORKSTREAMS = 2
    private val LARGE_TASK_SIGNALS = listOf(
        "tüm proje", "tum proje", "bütün dosyalar", "butun dosyalar", "birden fazla dosya",
        "çok dosya", "cok dosya", "kapsamlı", "kapsamli", "uçtan uca", "uctan uca",
        "güvenlik denetimi", "guvenlik denetimi", "refactor", "modüllere ayır", "modullere ayir",
    )
}
