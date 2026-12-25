package com.axonys.ai

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Identité du build installé (Phase 0, 14/12) : les builds de test étaient
 * indiscernables (`27 / 0.8.7` inchangé pendant plusieurs tranches), ce qui
 * rendait impossible de prouver quel code tourne sur l'appareil.
 *
 * Le libellé visible reste stable d'une tranche à l'autre (version + numéro
 * de build, incrémentés à chaque tranche) ; la date de compilation et
 * l'empreinte git courte ne vivent que dans le diagnostic partageable, pour
 * ne pas rendre les captures de test caduques chaque jour.
 */
data class BuildIdentity(
    val versionName: String,
    val versionCode: Int,
    val buildDateIso: String,
    val gitHash: String
) {
    /** Libellé court affiché dans les Réglages. */
    fun label(): String = "Version $versionName · build $versionCode"

    /** Texte partageable en un tap depuis les Réglages (aucun secret dedans). */
    fun diagnosticText(): String = buildString {
        appendLine("AxonysAI — diagnostic du build")
        appendLine("Version : $versionName")
        appendLine("Build : $versionCode")
        appendLine("Date de compilation : ${formatBuildDateFr(buildDateIso)}")
        appendLine("Empreinte : $gitHash")
        appendLine("Migrations attendues côté code : $EXPECTED_MIGRATIONS_LABEL")
        append("À joindre à toute capture d'écran du chat pour prouver le build installé.")
    }

    companion object {
        /**
         * Fenêtre de migrations du code au 15/12 : 98 montantes (001→098),
         * 96 descendantes. À mettre à jour à chaque nouvelle migration ;
         * `check_readiness` côté serveur reste la source de vérité exigée.
         */
        const val EXPECTED_MIGRATIONS_LABEL = "001 à 098 (98 migrations montantes)"

        fun current(): BuildIdentity = BuildIdentity(
            versionName = BuildConfig.VERSION_NAME,
            versionCode = BuildConfig.VERSION_CODE,
            buildDateIso = BuildConfig.BUILD_DATE,
            gitHash = BuildConfig.GIT_HASH
        )
    }
}

/** `2026-12-14` → `14 décembre 2026` ; entrée illisible rendue telle quelle. */
fun formatBuildDateFr(buildDateIso: String): String {
    val date = runCatching { LocalDate.parse(buildDateIso.trim()) }.getOrNull()
        ?: return buildDateIso
    return date.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRANCE))
}
