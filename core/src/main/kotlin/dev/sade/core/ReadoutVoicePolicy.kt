package dev.sade.core

/** Engine IDs are opaque: gender may only be inferred from explicit engine metadata. */
data class ReadoutVoiceCandidate(
    val name: String,
    val language: String,
    val quality: Int,
    val latency: Int,
    val networkRequired: Boolean,
    val features: Set<String> = emptySet(),
)

object ReadoutVoicePolicy {
    enum class Gender { MALE, FEMALE, UNKNOWN }
    private val male = Regex("(^|[^a-zçğıöşü])(male|erkek)([^a-zçğıöşü]|$)", RegexOption.IGNORE_CASE)
    private val female = Regex("(^|[^a-zçğıöşü])(female|kadın|kadin)([^a-zçğıöşü]|$)", RegexOption.IGNORE_CASE)

    fun gender(voice: ReadoutVoiceCandidate): Gender {
        val metadata = (voice.features + voice.name).joinToString(" ")
        return when {
            female.containsMatchIn(metadata) -> Gender.FEMALE
            male.containsMatchIn(metadata) -> Gender.MALE
            else -> Gender.UNKNOWN
        }
    }

    fun ranked(voices: List<ReadoutVoiceCandidate>): List<ReadoutVoiceCandidate> = voices
        .filter { it.language.equals("tr", ignoreCase = true) && "notInstalled" !in it.features }
        .sortedWith(compareByDescending<ReadoutVoiceCandidate> { it.quality }
            .thenBy { it.networkRequired }.thenBy { it.latency }.thenBy { it.name })

    fun automaticMale(voices: List<ReadoutVoiceCandidate>): ReadoutVoiceCandidate? =
        ranked(voices).firstOrNull { gender(it) == Gender.MALE }
}
