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

fun pickTaskDeadline(context: Context, onSelected: (String) -> Unit) {
    val initial = ZonedDateTime.now().plusHours(1)
    DatePickerDialog(context, { _, year, month, day ->
        TimePickerDialog(context, { _, hour, minute ->
            val deadline = TaskDeadlineCodec.encode(
                LocalDateTime.of(year, month + 1, day, hour, minute), ZoneId.systemDefault())
            if (deadline != null) onSelected(deadline)
            else android.widget.Toast.makeText(context, "Cette heure n’existe pas dans ce fuseau", android.widget.Toast.LENGTH_LONG).show()
        }, initial.hour, initial.minute, true).show()
    }, initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
}
