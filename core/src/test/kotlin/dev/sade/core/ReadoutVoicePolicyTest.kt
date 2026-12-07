package dev.sade.core

import org.junit.Assert.*
import org.junit.Test

class ReadoutVoicePolicyTest {
    private fun voice(name: String, quality: Int = 300, features: Set<String> = emptySet(), language: String = "tr") =
        ReadoutVoiceCandidate(name, language, quality, 100, false, features)

    @Test fun femaleDoesNotMatchMaleSubstring() {
        assertEquals(ReadoutVoicePolicy.Gender.FEMALE, ReadoutVoicePolicy.gender(voice("Turkish Female")))
        assertNull(ReadoutVoicePolicy.automaticMale(listOf(voice("Turkish Female"))))
    }

    @Test fun opaqueEngineIdsDoNotInventGender() {
        listOf("tr-tr-x-abc-local", "tr-tr-x-m00", "Ahmet", "tr-TR-language").forEach {
            assertEquals(ReadoutVoicePolicy.Gender.UNKNOWN, ReadoutVoicePolicy.gender(voice(it)))
        }
    }

    @Test fun explicitMaleUsesHighestQuality() {
        val selected = ReadoutVoicePolicy.automaticMale(listOf(
            voice("male-low", 200), voice("quality-female", 500),
            voice("engine-opaque", 400, setOf("gender=male")),
        ))
        assertEquals("engine-opaque", selected?.name)
    }

    @Test fun unavailableAndNonTurkishVoicesAreExcluded() {
        assertTrue(ReadoutVoicePolicy.ranked(listOf(
            voice("Male", features = setOf("notInstalled")), voice("Male US", language = "en"),
        )).isEmpty())
    }

    @Test fun qualityComesBeforeNetworkAndLatency() {
        val network = voice("network", 500).copy(networkRequired = true, latency = 500)
        assertEquals("network", ReadoutVoicePolicy.ranked(listOf(voice("local", 300), network)).first().name)
    }
}
