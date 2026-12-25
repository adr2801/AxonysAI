package com.axonys.ai.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * Jeu d'icônes Axonys sur mesure (grille 24 dp, formes géométriques angulaires) :
 * volontairement distinctes des pictogrammes Material génériques pour une
 * identité « technologie » cohérente entre la barre basse et le tiroir.
 */

/** Vue d'ensemble : anneau octogonal orbital et noyau central en losange. */
val AxonysIconOverview: ImageVector = ImageVector.Builder(
    name = "AxonysIconOverview",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
        // Octogone externe (r=9)
        moveTo(21f, 12f)
        lineTo(18.4f, 18.4f)
        lineTo(12f, 21f)
        lineTo(5.6f, 18.4f)
        lineTo(3f, 12f)
        lineTo(5.6f, 5.6f)
        lineTo(12f, 3f)
        lineTo(18.4f, 5.6f)
        close()
        // Octogone interne (r=6) : l'EvenOdd creuse l'anneau
        moveTo(18f, 12f)
        lineTo(16.2f, 16.2f)
        lineTo(12f, 18f)
        lineTo(7.8f, 16.2f)
        lineTo(6f, 12f)
        lineTo(7.8f, 7.8f)
        lineTo(12f, 6f)
        lineTo(16.2f, 7.8f)
        close()
    }
    path(fill = SolidColor(Color.Black)) {
        // Noyau central
        moveTo(14f, 12f)
        lineTo(12f, 14f)
        lineTo(10f, 12f)
        lineTo(12f, 10f)
        close()
    }
}.build()

/** Axonys (IA) : étincelle à quatre branches et satellite en losange. */
val AxonysIconSpark: ImageVector = ImageVector.Builder(
    name = "AxonysIconSpark",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(fill = SolidColor(Color.Black)) {
        moveTo(12f, 2f)
        lineTo(14.2f, 9.8f)
        lineTo(22f, 12f)
        lineTo(14.2f, 14.2f)
        lineTo(12f, 22f)
        lineTo(9.8f, 14.2f)
        lineTo(2f, 12f)
        lineTo(9.8f, 9.8f)
        close()
    }
    path(fill = SolidColor(Color.Black)) {
        moveTo(19.5f, 2.5f)
        lineTo(21f, 4f)
        lineTo(19.5f, 5.5f)
        lineTo(18f, 4f)
        close()
    }
}.build()

/** Priorités : cadres de visée aux quatre coins et point central. */
val AxonysIconFocus: ImageVector = ImageVector.Builder(
    name = "AxonysIconFocus",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(fill = SolidColor(Color.Black)) {
        // Coin haut-gauche
        moveTo(3f, 9f)
        lineTo(3f, 3f)
        lineTo(9f, 3f)
        lineTo(9f, 5f)
        lineTo(5f, 5f)
        lineTo(5f, 9f)
        close()
        // Coin haut-droit
        moveTo(15f, 3f)
        lineTo(21f, 3f)
        lineTo(21f, 9f)
        lineTo(19f, 9f)
        lineTo(19f, 5f)
        lineTo(15f, 5f)
        close()
        // Coin bas-gauche
        moveTo(3f, 15f)
        lineTo(5f, 15f)
        lineTo(5f, 19f)
        lineTo(9f, 19f)
        lineTo(9f, 21f)
        lineTo(3f, 21f)
        close()
        // Coin bas-droit
        moveTo(19f, 15f)
        lineTo(21f, 15f)
        lineTo(21f, 21f)
        lineTo(15f, 21f)
        lineTo(15f, 19f)
        lineTo(19f, 19f)
        close()
        // Point central en losange
        moveTo(14f, 12f)
        lineTo(12f, 14f)
        lineTo(10f, 12f)
        lineTo(12f, 10f)
        close()
    }
}.build()

/** Décisions : losange creux traversé d'une coche angulaire. */
val AxonysIconDecisions: ImageVector = ImageVector.Builder(
    name = "AxonysIconDecisions",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
        // Losange externe
        moveTo(12f, 2.5f)
        lineTo(21.5f, 12f)
        lineTo(12f, 21.5f)
        lineTo(2.5f, 12f)
        close()
        // Losange interne (creusé)
        moveTo(12f, 6f)
        lineTo(18f, 12f)
        lineTo(12f, 18f)
        lineTo(6f, 12f)
        close()
    }
    path(fill = SolidColor(Color.Black)) {
        // Coche angulaire épaisse
        moveTo(8f, 12.4f)
        lineTo(10.9f, 15.2f)
        lineTo(16.4f, 9.2f)
        lineTo(17.6f, 10.4f)
        lineTo(11f, 17.2f)
        lineTo(6.9f, 13.4f)
        close()
    }
}.build()

/** Réglages : trois curseurs angulaires à boutons en losange. */
val AxonysIconTune: ImageVector = ImageVector.Builder(
    name = "AxonysIconTune",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f
).apply {
    path(fill = SolidColor(Color.Black)) {
        // Barre haute + bouton (16,7)
        moveTo(3f, 6f)
        lineTo(21f, 6f)
        lineTo(21f, 8f)
        lineTo(3f, 8f)
        close()
        moveTo(18f, 7f)
        lineTo(16f, 9f)
        lineTo(14f, 7f)
        lineTo(16f, 5f)
        close()
        // Barre médiane + bouton (8,12)
        moveTo(3f, 11f)
        lineTo(21f, 11f)
        lineTo(21f, 13f)
        lineTo(3f, 13f)
        close()
        moveTo(10f, 12f)
        lineTo(8f, 14f)
        lineTo(6f, 12f)
        lineTo(8f, 10f)
        close()
        // Barre basse + bouton (13,17)
        moveTo(3f, 16f)
        lineTo(21f, 16f)
        lineTo(21f, 18f)
        lineTo(3f, 18f)
        close()
        moveTo(15f, 17f)
        lineTo(13f, 19f)
        lineTo(11f, 17f)
        lineTo(13f, 15f)
        close()
    }
}.build()
