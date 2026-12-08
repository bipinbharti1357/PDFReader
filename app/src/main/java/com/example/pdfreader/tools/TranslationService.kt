package com.example.pdfreader.tools

import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.languageid.LanguageIdentification
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await
import java.util.Locale

/**
 * On-device translation using ML Kit. The text never leaves the device; only the language
 * model (~30 MB per language) is downloaded once when a language pair is first used.
 */
class TranslationService {

    val supportedTargets: List<Pair<String, String>> by lazy {
        TranslateLanguage.getAllLanguages()
            .map { it to Locale.forLanguageTag(it).getDisplayName(Locale.getDefault()).replaceFirstChar(Char::titlecase) }
            .sortedBy { it.second }
    }

    /** Returns a BCP-47 tag for the dominant language of [text], or null if undetermined. */
    suspend fun detectLanguage(text: String): String? {
        val client = LanguageIdentification.getClient()
        return try {
            client.identifyLanguage(text.take(2000)).await().takeIf { it != "und" }
        } finally {
            client.close()
        }
    }

    suspend fun translate(paragraphs: List<String>, targetTag: String, sourceTag: String? = null): List<String> {
        val source = TranslateLanguage.fromLanguageTag(sourceTag ?: detectLanguage(paragraphs.joinToString(" ")) ?: "en")
            ?: throw IllegalArgumentException("The document language is not supported for translation.")
        val target = TranslateLanguage.fromLanguageTag(targetTag)
            ?: throw IllegalArgumentException("Target language is not supported.")
        if (source == target) return paragraphs
        val translator = Translation.getClient(
            TranslatorOptions.Builder().setSourceLanguage(source).setTargetLanguage(target).build()
        )
        try {
            translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            return paragraphs.map { translator.translate(it).await() }
        } finally {
            translator.close()
        }
    }
}
