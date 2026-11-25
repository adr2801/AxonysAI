package com.axonys.ai.xr

import com.google.ai.client.generativeai.GenerativeModel
import com.google.ai.client.generativeai.type.content
import android.util.Log

class AxonysAiClient(private val apiKey: String) {
    // 1. On définit le modèle (le cerveau spécifique) si la clé est renseignée
    private val model: GenerativeModel? = if (apiKey.isNotBlank()) {
        try {
            GenerativeModel(
                modelName = "gemini-1.5-flash",
                apiKey = apiKey,
                systemInstruction = content { 
                    text("Tu es Axonys, l'intelligence artificielle des lunettes XR. " +
                         "Réponds de manière concise, polie et directe. " +
                         "IMPORTANT : Ne donne QUE la réponse finale destinée à l'utilisateur. " +
                         "Pas d'astérisques, pas de 'Pensée :', pas de formatage spécial.")
                }
            )
        } catch (e: Exception) {
            Log.e("AxonysAI", "Erreur initialisation GenerativeModel : ${e.message}")
            null
        }
    } else {
        Log.w("AxonysAI", "GEMINI_API_KEY non configurée.")
        null
    }

    // 2. On crée la fonction pour discuter
    suspend fun getResponse(userMessage: String): String {
        val generativeModel = model ?: return "Clé API Gemini non configurée. Veuillez renseigner GEMINI_API_KEY dans local.properties."
        return try {
            val response = generativeModel.generateContent(userMessage)
            val fullText = response.text ?: ""
            
            Log.d("AxonysAI", "FULL_START\n$fullText\nFULL_END")

            // 1. Filtrage initial des lignes de métadonnées de l'IA
            val validLines = fullText.lines().filter { line ->
                val l = line.trim().lowercase()
                !l.contains("thought:") && 
                !l.contains("pensée :") &&
                !l.contains("reasoning:") &&
                !l.contains("analysis:") &&
                !l.contains("user input:") &&
                !l.contains("persona:") &&
                !l.contains("language:") &&
                !l.contains("meaning:") &&
                !l.contains("drafting:") &&
                !l.contains("concise?") &&
                !l.contains("polite?") &&
                !l.contains("useful?") &&
                !l.contains("formatting?") &&
                !l.contains("asterisks?") &&
                l.isNotBlank()
            }

            // 2. Nettoyage global du texte (on traite le bloc entier)
            var rawText = validLines.joinToString(" ")
            
            // On retire les blocs entre parenthèses (souvent des traductions ou notes)
            rawText = rawText.replace(Regex("\\(.*?\\)"), "")
            
            // On retire les guillemets, les astérisques et les puces en début de segment
            rawText = rawText.replace("\"", "")
                .replace("*", "")
                .replace(Regex("(?i)^.*?\\?\\s*(yes|no)\\.?\\s*"), "")
                .trim()

            // 3. Déduplication intelligente au niveau des PHRASES
            // On sépare par les signes de ponctuation de fin de phrase
            val sentences = rawText.split(Regex("(?<=[.!?])\\s+"))
            val uniqueSentences = mutableListOf<String>()
            
            for (s in sentences) {
                val cleanedS = s.trim()
                // On vérifie si la phrase n'est pas déjà présente (ignorer la casse et les espaces)
                if (cleanedS.length > 1 && !uniqueSentences.any { it.equals(cleanedS, ignoreCase = true) }) {
                    uniqueSentences.add(cleanedS)
                }
            }

            var cleanText = uniqueSentences.joinToString(" ").trim()

            if (cleanText.isBlank()) {
                // Secours ultime : on prend le texte brut sans les symboles
                cleanText = fullText.replace("*", "").replace("\"", "").replace(Regex("\\(.*?\\)"), "").trim()
                if (cleanText.isBlank()) cleanText = "Je n'ai pas pu générer de réponse."
            }
            
            cleanText
        } catch (e: Exception) {
            Log.e("AxonysAI", "Erreur Gemini : " + e.message)
            "Désolé, j'ai un problème de connexion."
        }
    }
}