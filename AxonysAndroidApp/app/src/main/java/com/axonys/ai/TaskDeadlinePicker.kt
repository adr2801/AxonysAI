package com.axonys.ai

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import java.time.Instant
import java.time.OffsetDateTime
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object TaskDeadlineCodec {
    fun encode(local: LocalDateTime, zone: ZoneId): String? {
        val offsets = zone.rules.getValidOffsets(local)
        return offsets.firstOrNull()?.let { local.toInstant(it).toString() }
    }

    fun display(value: String): String = runCatching {
        OffsetDateTime.parse(value).atZoneSameInstant(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
    }.getOrDefault(value)

    /** Affichage tolérant (Phase 9) : ISO avec offset, ou date/heure
     *  séparées par un espace (formats BDD historiques de la mémoire),
     *  sinon la valeur telle quelle. Jamais de « AAAA-MM-JJ » tronqué. */
    fun displayLoose(value: String): String {
        val strict = display(value)
        if (strict != value) return strict
        return runCatching {
            LocalDateTime.parse(value.trim().replace(" ", "T"))
                .format(DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"))
        }.getOrDefault(value)
    }

    /** Étiquette relative d'un instant passé (« il y a 2 h »), repli affichage absolu. */
    fun relativeLabel(value: String?): String {
        val parsed = value?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            ?: return display(value ?: "")
        val minutes = java.time.Duration.between(parsed.toInstant(), Instant.now()).toMinutes()
        return when {
            minutes < 1 -> "à l'instant"
            minutes < 60 -> "il y a $minutes min"
            minutes < 60 * 24 -> "il y a ${minutes / 60} h"
            else -> "il y a ${minutes / (60 * 24)} j"
        }
    }

    /** Expiration relative honnête d'une proposition (« expire dans 2 h »). */
    fun expiryLabel(value: String?): String {
        val parsed = value?.let { runCatching { OffsetDateTime.parse(it) }.getOrNull() }
            ?: return display(value ?: "")
        val minutes = java.time.Duration.between(Instant.now(), parsed.toInstant()).toMinutes()
        return when {
            minutes <= 0 -> "expirée"
            minutes < 60 -> "expire dans $minutes min"
            minutes < 60 * 48 -> "expire dans ${minutes / 60} h"
            else -> "expire dans ${minutes / (60 * 24)} j"
        }
    }
}

object TaskReminderLabels {
    val PRESETS_MINUTES = listOf(0, 5, 15, 30, 60, 120, 180, 1440, 2880)

    fun sanitize(minutes: Int?): Int = (minutes ?: 15).coerceIn(0, 10080)

    fun reminderLabel(minutes: Int?): String {
        val m = sanitize(minutes)
        return when {
            m == 0 -> "À l'heure"
            m in 1..59 -> "$m min avant"
            m == 60 -> "1 h avant"
            m in 61..1439 -> {
                val h = m / 60
                val r = m % 60
                if (r == 0) "$h h avant" else "$h h $r avant"
            }
            m == 1440 -> "1 jour avant"
            else -> {
                val d = m / 1440
                val rem = m % 1440
                if (rem == 0) "$d jours avant" else "$d j ${rem / 60} h avant"
            }
        }
    }

    fun repeatLabel(rule: String?): String = when (rule) {
        "daily" -> "Quotidien"
        "weekly" -> "Hebdomadaire"
        "monthly" -> "Mensuel"
        else -> "Jamais"
    }

    fun sanitizeRepeat(rule: String?): String? =
        rule?.takeIf { it in setOf("daily", "weekly", "monthly") }
}

fun pickTaskDeadline(
    context: Context,
    onSelected: (String) -> Unit,
    onError: (String) -> Unit = {
        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show()
    }
) {
    val initial = ZonedDateTime.now().plusHours(1)
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            val deadline = TaskDeadlineCodec.encode(
                LocalDateTime.of(year, month + 1, day, hour, minute), ZoneId.systemDefault())
            if (deadline != null) onSelected(deadline)
            else onError("Cette heure n’existe pas dans ce fuseau. Choisis un autre horaire.")
        }, initial.hour, initial.minute, true).show()
    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
}
