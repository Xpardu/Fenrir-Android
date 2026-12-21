package com.phoneuse.agent

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticTaskModeSelectorTest {
    @Test fun selectsTaskExpertiseFromTurkishRequests() {
        assertEquals(TaskMode.CYBER_SECURITY, AutomaticTaskModeSelector.selectTaskMode("Projede güvenlik açığı testi yap"))
        assertEquals(TaskMode.DEVELOPER, AutomaticTaskModeSelector.selectTaskMode("Kotlin kodundaki bug'ı düzelt"))
        assertEquals(TaskMode.SCREEN_CONTROL, AutomaticTaskModeSelector.selectTaskMode("Telefonda ayarları aç ve ekrana bak"))
        assertEquals(TaskMode.RESEARCH, AutomaticTaskModeSelector.selectTaskMode("Van depremi hakkında araştırma yap"))
        assertEquals(TaskMode.PRIVACY, AutomaticTaskModeSelector.selectTaskMode("Kişisel verilerimi gizle ve izinleri kontrol et"))
        assertEquals(TaskMode.WRITING, AutomaticTaskModeSelector.selectTaskMode("Bir açıklama yaz"))
        assertEquals(TaskMode.LEARNING, AutomaticTaskModeSelector.selectTaskMode("Rust dilini adım adım öğret"))
        assertEquals(TaskMode.VISUAL, AutomaticTaskModeSelector.selectTaskMode("Bir görsel oluştur"))
        assertEquals(TaskMode.GAMER, AutomaticTaskModeSelector.selectTaskMode("Bu oyun için build öner"))
        assertEquals(TaskMode.FAST, AutomaticTaskModeSelector.selectTaskMode("Sadece sonucu söyle, kısa cevap"))
    }

    @Test fun taskModeOverridesPersonaSoOnlyOneModeIsActive() {
        val selected = AutomaticTaskModeSelector.select("Rust kodunu debug et", PersonalityMode.JARVIS)
        assertEquals(PersonalityMode.NORMAL, selected.personality)
        assertEquals(TaskMode.DEVELOPER, selected.taskMode)
        assertTrue(selected.selectedAutomatically)
    }

    @Test fun automaticallySelectsPersonalityModesForMatchingWork() {
        assertEquals(PersonalityMode.JARVIS, AutomaticTaskModeSelector.select("Günümü planla", PersonalityMode.NORMAL).personality)
        assertEquals(PersonalityMode.ULTRON, AutomaticTaskModeSelector.select("Bana stratejik analiz yap", PersonalityMode.NORMAL).personality)
        assertEquals(PersonalityMode.TACTICAL, AutomaticTaskModeSelector.select("Acil durum planı hazırla", PersonalityMode.NORMAL).personality)
        assertEquals(PersonalityMode.DARK_FENRIR, AutomaticTaskModeSelector.select("Bunu alaycı cevapla", PersonalityMode.NORMAL).personality)
    }

    @Test fun ordinaryConversationPreservesTheChosenPersona() {
        val selected = AutomaticTaskModeSelector.select("Naber Fenrir?", PersonalityMode.DARK_FENRIR)
        assertEquals(PersonalityMode.DARK_FENRIR, selected.personality)
        assertEquals(TaskMode.AUTO, selected.taskMode)
        assertFalse(selected.selectedAutomatically)
    }

    @Test fun multiAgentRequiresIndependentWorkAndAnIsolatedRuntime() {
        assertFalse(MultiAgentAutoPolicy.evaluate("Tüm proje güvenlik denetimi", 3, false).useMultiAgent)
        assertFalse(MultiAgentAutoPolicy.evaluate("Bir dosyayı düzelt", 1, true).useMultiAgent)
        val decision = MultiAgentAutoPolicy.evaluate("Tüm proje güvenlik denetimi", 3, true)
        assertTrue(decision.useMultiAgent)
        assertEquals(2, decision.maxAgents)
        assertFalse(MultiAgentAutoPolicy.evaluate("Tüm proje", 13, true).useMultiAgent)
    }
}
