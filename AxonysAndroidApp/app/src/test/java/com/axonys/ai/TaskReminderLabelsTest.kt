package com.axonys.ai

import org.junit.Assert.assertEquals
import org.junit.Test

class TaskReminderLabelsTest {
    @Test fun reminderLabelsMinutesHoursDays() {
        assertEquals("À l'heure", TaskReminderLabels.reminderLabel(0))
        assertEquals("5 min avant", TaskReminderLabels.reminderLabel(5))
        assertEquals("15 min avant", TaskReminderLabels.reminderLabel(15))
        assertEquals("1 h avant", TaskReminderLabels.reminderLabel(60))
        assertEquals("2 h avant", TaskReminderLabels.reminderLabel(120))
        assertEquals("1 jour avant", TaskReminderLabels.reminderLabel(1440))
        assertEquals("2 jours avant", TaskReminderLabels.reminderLabel(2880))
    }

    @Test fun reminderSanitizeClamps() {
        assertEquals(15, TaskReminderLabels.sanitize(null))
        assertEquals(0, TaskReminderLabels.sanitize(-5))
        assertEquals(10080, TaskReminderLabels.sanitize(99999))
    }

    @Test fun repeatLabels() {
        assertEquals("Jamais", TaskReminderLabels.repeatLabel(null))
        assertEquals("Quotidien", TaskReminderLabels.repeatLabel("daily"))
        assertEquals("Hebdomadaire", TaskReminderLabels.repeatLabel("weekly"))
        assertEquals("Mensuel", TaskReminderLabels.repeatLabel("monthly"))
        assertEquals("Jamais", TaskReminderLabels.repeatLabel("yearly"))
    }
}
