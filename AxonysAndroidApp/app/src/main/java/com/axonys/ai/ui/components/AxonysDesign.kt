package com.axonys.ai.ui.components

import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Assessment
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Psychology
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.KeyboardType
import com.axonys.ai.AxonUiSchemaResponse
import com.axonys.ai.AxonUiField
import com.axonys.ai.MainViewModel
import com.axonys.ai.TaskDeadlineCodec

/**
 * Phase A — système de design Axonys : jetons et composants partagés.
 * Règle : plus aucune valeur visuelle ad hoc (rayon, opacité, espacement)
 * dans les écrans — tout passe par ici, un seul aspect partout.
 */
object AxonysSpacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val xl: Dp = 24.dp
}

object AxonysRadii {
    val card: Dp = 10.dp
    val row: Dp = 8.dp
    val button: Dp = 8.dp
    val chip: Dp = 6.dp
    val pill: Dp = 20.dp
    val dialog: Dp = 12.dp
}

enum class AxonysTone { Info, Success, Warning, Error, Neutral }

/** Couleur de fond pour un chip/chip-like selon le ton. */
@Composable
fun toneContainer(tone: AxonysTone): Color = when (tone) {
    AxonysTone.Info -> MaterialTheme.colorScheme.surfaceVariant
    AxonysTone.Success -> AxonysColors.Emerald.copy(alpha = 0.12f)
    AxonysTone.Warning -> AxonysColors.Amber.copy(alpha = 0.12f)
    AxonysTone.Error -> MaterialTheme.colorScheme.error.copy(alpha = 0.12f)
    AxonysTone.Neutral -> MaterialTheme.colorScheme.surfaceContainerHighest
}

/** Couleur de texte/contenu pour un chip/chip-like selon le ton. */
@Composable
fun toneContent(tone: AxonysTone): Color = when (tone) {
    AxonysTone.Info -> MaterialTheme.colorScheme.onSurfaceVariant
    AxonysTone.Success -> AxonysColors.Emerald
    AxonysTone.Warning -> AxonysColors.Amber
    AxonysTone.Error -> MaterialTheme.colorScheme.error
    AxonysTone.Neutral -> MaterialTheme.colorScheme.onSurface
}

@Composable
fun AxonysStatusChip(
    text: String,
    tone: AxonysTone,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(AxonysRadii.chip),
        color = toneContainer(tone),
        contentColor = toneContent(tone)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(
                horizontal = AxonysSpacing.sm, vertical = AxonysSpacing.xs
            )
        )
    }
}

fun proposalStatusLabel(status: String): String = when (status) {
    "awaiting_confirmation" -> "À décider"
    "accepted" -> "Confirmée"
    "completed" -> "Terminée"
    "failed" -> "Échouée"
    "execution_unknown" -> "Résultat à vérifier"
    "rejected" -> "Refusée"
    "dismissed" -> "Ignorée"
    "expired" -> "Expirée"
    "undone" -> "Annulée"
    "executed" -> "Exécutée"
    else -> status
}

fun proposalStatusTone(status: String): AxonysTone = when (status) {
    "awaiting_confirmation" -> AxonysTone.Warning
    "accepted" -> AxonysTone.Info
    "completed" -> AxonysTone.Success
    "failed" -> AxonysTone.Error
    "execution_unknown" -> AxonysTone.Warning
    "rejected" -> AxonysTone.Neutral
    "dismissed" -> AxonysTone.Neutral
    "expired" -> AxonysTone.Error
    "undone" -> AxonysTone.Info
    "executed" -> AxonysTone.Success
    else -> AxonysTone.Neutral
}

/** Carte standard : surface mate, bordure fine 1px, pas d'effets superflus.
 *  Exception : accent = barre latérale pleine hauteur de la couleur donnée
 *  (états qui doivent se repérer d'un coup d'œil, ex. « à décider »).
 *  Volontairement pas de bordure en dégradé : certains moteurs de rendu
 *  (Paparazzi/layoutlib) la peignent en noir. */
/** Bouton plein unique : rayon du système, jamais de 12.dp local. */
@Composable
fun AxonysPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(AxonysRadii.row),
        modifier = modifier
    ) { Text(text) }
}

/** Bouton contour unique, option destructive (texte + contour erreur),
 *  option icône de tête (ex. « Nouveau canal »). */
@Composable
fun AxonysOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(AxonysRadii.row),
        colors = if (destructive) {
            ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
        } else {
            ButtonDefaults.outlinedButtonColors()
        },
        modifier = modifier
    ) {
        icon?.let {
            Icon(imageVector = it, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(AxonysSpacing.sm))
        }
        Text(text)
    }
}

/** Bouton texte danger (abandons, suppressions) : un seul rouge texte. */
@Composable
fun AxonysDangerTextButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    TextButton(onClick = onClick, enabled = enabled, modifier = modifier) {
        Text(
            text,
            color = if (enabled) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        )
    }
}

/** Interrupteur signature : piste et pastille aux couleurs de la marque,
 *  jamais le gris-vert stock. */
@Composable
fun AxonysSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            // Émeraude = ON (seule couleur d'état du système) ; zinc éteint.
            checkedTrackColor = AxonysColors.Emerald,
            checkedThumbColor = MaterialTheme.colorScheme.onSurface,
            uncheckedTrackColor = MaterialTheme.colorScheme.outlineVariant,
            uncheckedThumbColor = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

/** Dialogue signature : coins 24, titre semi-gras, variante danger pour les
 *  confirmations destructrices. Remplace les AlertDialog stock. */
@Composable
fun AxonysDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    dismissLabel: String? = null,
    onDismiss: () -> Unit = {},
    danger: Boolean = false,
    confirmEnabled: Boolean = true,
    messageContent: (@Composable () -> Unit)? = null
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(AxonysRadii.dialog),
        title = {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        },
        text = {
            messageContent ?: Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            if (danger) {
                AxonysDangerTextButton(text = confirmLabel, onClick = onConfirm, enabled = confirmEnabled)
            } else {
                TextButton(onClick = onConfirm, enabled = confirmEnabled) { Text(confirmLabel) }
            }
        },
        dismissButton = {
            dismissLabel?.let { TextButton(onClick = onDismiss) { Text(it) } }
        },
    )
}

/** Bouton menu signature : vraie icône, harmonisée avec le thème actif.
 *  Teinte et fond surchargeables (ex. couleur du fil dans le chat). */
@Composable
fun AxonysMenuButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    container: Color? = null,
    open: Boolean = true
) {
    FilledTonalIconButton(
        onClick = onClick,
        shape = RoundedCornerShape(AxonysRadii.row),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = container ?: MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
            contentColor = tint ?: MaterialTheme.colorScheme.primary
        ),
        modifier = modifier
    ) {
        Icon(
            imageVector = if (open) Icons.Filled.Menu else Icons.Filled.Close,
            contentDescription = if (open) "Ouvrir le menu" else "Fermer le menu"
        )
    }
}

/** Sélecteur segmenté signature : pilules dans un rail, pas d'onglets stock.
 *  Sert les fusions d'écrans (ex. Suivis : Moniteurs | Veilles). */
/** Animations système réduites (`ANIMATOR_DURATION_SCALE` = 0) : les
 *  animations décoratives se figent sur une valeur neutre. Repli « animé »
 *  si le réglage est illisible. Extrait de l'Avatar (Phase 1) et partagé
 *  depuis la Phase 9 (§12 : coupables par le système, partout). */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE
            )
        }.getOrDefault(1f) == 0f
    }
}

@Composable
fun AxonysSegment(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(AxonysRadii.pill),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(AxonysSpacing.xs),
            horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.xs)
        ) {
            options.forEachIndexed { index, label ->
                val active = index == selected
                Surface(
                    onClick = { onSelect(index) },
                    shape = RoundedCornerShape(AxonysRadii.pill),
                    color = if (active) MaterialTheme.colorScheme.primaryContainer
                    else Color.Transparent,
                    // Phase 9 (§12) : même contrat TalkBack que la barre du
                    // bas (rôle d'onglet + sélection annoncée), porté ici
                    // une fois pour Suivis, Mémoire et le panneau agent.
                    modifier = Modifier.weight(1f)
                        .semantics(mergeDescendants = true) {
                            role = Role.Tab
                            this.selected = active
                            contentDescription = label
                        }
                ) {
                    Text(
                        label,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (active) MaterialTheme.colorScheme.onPrimaryContainer
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        modifier = Modifier.padding(
                            horizontal = AxonysSpacing.sm, vertical = AxonysSpacing.sm
                        )
                    )
                }
            }
        }
    }
}

/** Écran vide signature : illustration + titre + sous-titre, centré. */
@Composable
fun AxonysEmptyState(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(AxonysSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Filled.Assessment,
            contentDescription = null,
            modifier = Modifier
                .size(96.dp)
                .padding(AxonysSpacing.xl)
        )
        Spacer(Modifier.height(AxonysSpacing.md))
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        subtitle?.let {
            Spacer(Modifier.height(AxonysSpacing.sm))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AxonysSpacing.lg))
            FilledTonalButton(
                onClick = onAction
            ) { Text(actionLabel) }
        }
    }
}

/** État erreur signature : cause en langage humain + action de reprise.
 *  Phase 9 (§12) : remplace les boîtes maison par écran ; le message ne
 *  montre jamais de code ou de réponse serveur brute. */
@Composable
fun AxonysErrorState(
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(AxonysSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Filled.Error,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(AxonysSpacing.md))
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(AxonysSpacing.lg))
            FilledTonalButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Titre d'écran standard : titre gras + sous-titre optionnel. */
@Composable
fun AxonysScreenTitle(
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        // Couleur explicite (audit UI v14) : jamais un titre presque noir sur
        // fond sombre, quel que soit le contexte de composition local.
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurface
        )
        subtitle?.let {
            Spacer(Modifier.height(AxonysSpacing.xs))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Formulaire générique AXON simplifié : rendu piloté par ui_hints.fields[].
 *  Utilise uniquement OutlinedTextField pour tous les types de widgets.
 *  Pour "select", affiche les options dans le helper text.
 *  Retourne les arguments remplis via onConfirm(arguments). */
@Composable
fun AxonConfirmForm(
    uiSchema: AxonUiSchemaResponse,
    initialArguments: Map<String, Any?> = emptyMap(),
    onConfirm: (Map<String, Any?>) -> Unit,
    onDismiss: () -> Unit,
    isLoading: Boolean = false
) {
    // État local des champs : Map<fieldName, value>
    val values = remember { mutableStateMapOf<String, Any?>() }

    // Initialiser avec les valeurs par défaut du schéma si dispo
    LaunchedEffect(uiSchema) {
        val initial = mutableMapOf<String, Any?>()
        val schema = uiSchema.schema
        if (schema is Map<*, *>) {
            val props = schema["properties"] as? Map<*, *>
            props?.forEach { (key, propDef) ->
                if (propDef is Map<*, *>) {
                    val default = propDef["default"]
                    if (default != null) initial[key as String] = default
                }
            }
        }
        // Préremplissage depuis la proposition : l'utilisateur corrige ou
        // confirme, il ne remplit jamais un formulaire vierge.
        initialArguments.forEach { (key, value) ->
            when (value) {
                is Boolean -> initial[key] = value
                is Number -> initial[key] = if (value.toDouble() % 1.0 == 0.0) {
                    value.toLong().toString()
                } else {
                    value.toString()
                }
                is String -> initial[key] = value
                else -> Unit
            }
        }
        uiSchema.ui_hints.fields.forEach { field ->
            if (field.widget == "hidden" && !initial.containsKey(field.name)) {
                initial[field.name] = ""
            }
        }
        values.clear()
        values.putAll(initial)
    }

    val allValid = uiSchema.ui_hints.fields.all { field ->
        !field.required || (values[field.name]?.toString()?.isNotBlank() == true)
    }

    Surface(
        shape = RoundedCornerShape(AxonysRadii.dialog),
        modifier = Modifier.padding(AxonysSpacing.lg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(AxonysSpacing.lg)
                .verticalScroll(rememberScrollState())
        ) {
            // Titre + description
            Text(
                uiSchema.title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (uiSchema.description.isNotBlank()) {
                Spacer(Modifier.height(AxonysSpacing.xs))
                Text(
                    uiSchema.description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(AxonysSpacing.md))

            // Champs
            uiSchema.ui_hints.fields.forEach { field ->
                when (field.widget) {
                    "hidden" -> {
                        // Champ invisible mais conservé dans la map pour validation
                        if (!values.containsKey(field.name)) {
                            values[field.name] = ""
                        }
                    }
                    "text", "email", "number", "date", "datetime", "textarea" -> {
                        AxonFormTextField(field, values)
                    }
                    "select" -> {
                        AxonFormSelectSimple(field, values)
                    }
                    "checkbox" -> {
                        AxonFormCheckbox(field, values)
                    }
                    else -> {
                        AxonFormTextField(field.copy(widget = "text"), values)
                    }
                }
                Spacer(Modifier.height(AxonysSpacing.sm))
            }

            Spacer(Modifier.height(AxonysSpacing.md))

            // Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
            ) {
                TextButton(onClick = onDismiss) { Text("Annuler") }
                Button(
                    onClick = {
                        val args = values.toMap()
                        onConfirm(args)
                    },
                    enabled = allValid && !isLoading
                ) {
                    if (isLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp))
                    } else {
                        Text("Confirmer")
                    }
                }
            }
        }
    }
}

@Composable
private fun AxonFormTextField(
    field: AxonUiField,
    values: MutableMap<String, Any?>
) {
    val isTextArea = field.widget == "textarea"
    val keyboardType = when (field.widget) {
        "email" -> KeyboardType.Email
        "number" -> KeyboardType.Number
        else -> KeyboardType.Text
    }
    val currentValue = values[field.name] as? String

    OutlinedTextField(
        value = currentValue ?: "",
        onValueChange = { v ->
            values[field.name] = v.takeIf { it.isNotBlank() }
        },
        modifier = Modifier.fillMaxWidth(),
        singleLine = !isTextArea,
        minLines = if (isTextArea) 3 else 1,
        maxLines = if (isTextArea) 6 else 1,
        label = { Text(field.label) },
        placeholder = { field.placeholder?.let { Text(it) } },
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        supportingText = {
            val opts = field.options
            val helper = field.helper_text
            if (!opts.isNullOrEmpty()) {
                Text("Options: ${opts.joinToString(", ") { it.label }}")
            } else if (helper != null) {
                Text(helper)
            }
        },
        isError = field.required && (currentValue?.isBlank() == true),
    )
}

@Composable
private fun AxonFormSelectSimple(
    field: AxonUiField,
    values: MutableMap<String, Any?>
) {
    val currentValue = values[field.name] as? String
    val options = field.options ?: emptyList()
    val displayLabel = currentValue?.let { v ->
        options.find { it.value == v }?.label ?: v
    } ?: field.placeholder ?: "Sélectionner…"

    var expanded by remember { mutableStateOf(false) }
    Box(modifier = Modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = displayLabel,
            onValueChange = {},
            modifier = Modifier.fillMaxWidth().clickable { expanded = true },
            label = { Text(field.label) },
            supportingText = {
                Text("Options: ${options.joinToString(", ") { it.label }}")
            },
            isError = field.required && currentValue?.isBlank() != false,
            readOnly = true,
            trailingIcon = { Icon(Icons.Filled.ArrowDropDown, contentDescription = null) }
        )
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            modifier = Modifier.fillMaxWidth()
        ) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(option.label) },
                    onClick = {
                        values[field.name] = option.value
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun AxonFormCheckbox(
    field: AxonUiField,
    values: MutableMap<String, Any?>
) {
    val checked = values[field.name] as? Boolean ?: false
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(AxonysSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Switch(checked = checked, onCheckedChange = {
            values[field.name] = it
        })
        Spacer(Modifier.width(AxonysSpacing.sm))
        Text(field.label, style = MaterialTheme.typography.bodyMedium)
    }
}

/** Carte signature Axonys : surface mate (surface, pas surfaceContainer),
 *  bordure fine 1px outlineVariant, rayon unifié, padding interne 16dp. */
@Composable
fun AxonysCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val cardColors = CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface
    )
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    val contentModifier = Modifier.padding(AxonysSpacing.lg) // 16dp
    if (onClick != null) {
        Card(
            onClick = onClick,
            modifier = modifier,
            shape = RoundedCornerShape(AxonysRadii.card),
            colors = cardColors,
            border = border
        ) {
            Column(modifier = contentModifier) {
                content()
            }
        }
    } else {
        Card(
            modifier = modifier,
            shape = RoundedCornerShape(AxonysRadii.card),
            colors = cardColors,
            border = border
        ) {
            Column(modifier = contentModifier) {
                content()
            }
        }
    }
}

/** Ligne signature : titre + sous-titre optionnel + trailing optionnel (composable). */
@Composable
fun AxonysRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val rowModifier = modifier
        .fillMaxWidth()
        .padding(vertical = AxonysSpacing.xs)
        .let { if (onClick != null) it.combinedClickable(onClick = onClick) else it }

    Surface(
        modifier = rowModifier,
        color = Color.Transparent
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                subtitle?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (trailing != null) {
                trailing()
            }
        }
    }
}

/** Section signature : titre + contenu, option compteur. */
@Composable
fun AxonysSection(
    title: String,
    count: Int? = null,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            count?.takeIf { it > 0 }?.let {
                Text("($it)", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(AxonysSpacing.xs))
        content()
    }
}

/** Séparateur signature : trait fin, marges standard. */
@Composable
fun AxonysDivider(modifier: Modifier = Modifier) {
    HorizontalDivider(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = AxonysSpacing.xs),
        color = MaterialTheme.colorScheme.outlineVariant,
        thickness = 1.dp
    )
}

/** Légende signature : texte secondaire, option action. */
@Composable
fun AxonysCaption(
    text: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = AxonysSpacing.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Légende pour messages en attente d'envoi : style discret, aligné à droite. */
@Composable
fun AxonysPendingCaption(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
        modifier = modifier
    )
}

/** Radio signature : pastille unique, couleurs marque. */
@Composable
fun AxonysRadio(
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    RadioButton(
        selected = selected,
        onClick = onClick,
        modifier = modifier,
        colors = RadioButtonDefaults.colors(
            selectedColor = AxonysColors.Emerald,
            unselectedColor = MaterialTheme.colorScheme.outlineVariant
        )
    )
}

/**
 * Présence de l'agent : pastille d'état réelle + libellé + prochaine échéance.
 * Réutilisable : accueil, en-tête Discussion, tiroir. Cible 48 dp vers le panneau agent.
 *
 * [compact] (en-tête Discussion, Phase 0 du 14/12) : la pastille ne prend
 * PAS toute la largeur — en `fillMaxWidth()` dans la `Row` d'en-tête, elle
 * était mesurée en premier et compressait la colonne avatar + nom du fil à
 * zéro, rendant l'avatar invisible sur appareil alors que le code le
 * dessinait sans condition. En compact : largeur du contenu, échéance
 * masquée (visible sur l'accueil en pleine largeur).
 */
@Composable
fun AgentPresence(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    compact: Boolean = false
) {
    val stateText = when {
        viewModel.agentReadiness?.delivery_enabled == false -> "Serveur en pause"
        viewModel.agentReadiness?.shadow_mode == true -> "Observation cloud"
        !viewModel.cloudAgentEnabled -> "Pause globale"
        viewModel.agentReadiness?.background_enabled == false -> "Boucles cloud désactivées"
        viewModel.agentMcpActionsEnabled -> "Actif"
        viewModel.anticipationBackgroundEnabled -> "Analyse en arrière-plan"
        else -> "En attente"
    }
    val stateColor = when {
        viewModel.agentReadiness?.shadow_mode == true -> AxonysColors.Amber
        !viewModel.cloudAgentEnabled || viewModel.agentReadiness?.delivery_enabled == false ->
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        viewModel.agentMcpActionsEnabled -> AxonysColors.Emerald
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val nextDue = if (compact) null else viewModel.agentReadiness?.next_proactive_window_at?.let {
        TaskDeadlineCodec.display(it)
    }
    val presence = avatarPresenceForServer(
        deliveryEnabled = viewModel.agentReadiness?.delivery_enabled,
        shadowMode = viewModel.agentReadiness?.shadow_mode == true,
        agentEnabled = viewModel.cloudAgentEnabled,
        backgroundEnabled = viewModel.agentReadiness?.background_enabled
    )

    val clickable = onClick != null
    Surface(
        modifier = modifier
            .then(if (compact) Modifier else Modifier.fillMaxWidth())
            .heightIn(min = 48.dp)
            .semantics {
                contentDescription = avatarPresenceLabel(
                    presence, viewModel.identity.displayName)
            }
            .then(if (clickable) Modifier
                .then(if (compact) Modifier else Modifier.fillMaxWidth())
                .clickable { onClick() }
                .combinedClickable(
                    onClick = { onClick() },
                    onLongClick = { onClick() }
                )
            else Modifier),
        shape = RoundedCornerShape(AxonysRadii.chip),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = AxonysSpacing.md, vertical = AxonysSpacing.xs),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AxonysSpacing.sm)
        ) {
            // Pastille d'état
            Box(
                modifier = Modifier.size(8.dp),
                contentAlignment = Alignment.Center
            ) {
                Surface(
                    modifier = Modifier.size(8.dp),
                    shape = RoundedCornerShape(4.dp),
                    color = stateColor
                ) {}
            }
            // Libellé + échéance
            Column {
                Text(
                    text = stateText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                nextDue?.let {
                    Text(
                        text = "Prochaine analyse ~$it",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            if (!compact) {
                Spacer(modifier = Modifier.weight(1f))
            }
            if (clickable) {
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = "Ouvrir le panneau agent",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Icône de navigation avec badge optionnel. */
@Composable
private fun NavIconWithBadge(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    badgeCount: Int?,
    threadColor: Color
) {
    Box {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.padding(top = 4.dp),
            tint = threadColor
        )
        if (badgeCount != null && badgeCount > 0) {
            Badge(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = -4.dp, y = 4.dp)
            ) {
                Text(
                    text = if (badgeCount > 99) "99+" else badgeCount.toString(),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp),
                    color = MaterialTheme.colorScheme.onError
                )
            }
        }
    }
}

/**
 * Barre basse : 5 destinations — les 5 pages du pager. Réglages est en
 * accès direct (page 4, restauré le 17/12 sur correction explicite :
 * l'absorption dans le centre par tap avatar était une proposition non
 * demandée) ; le centre de contrôle reste distinct, ouvert par l'avatar.
 * Libellés **toujours visibles** et sémantique TalkBack complète (rôle
 * d'onglet, état sélectionné, badge annoncé) : plus aucune destination à
 * deviner aux icônes.
 */
@Composable
fun AxonysBottomNavigation(
    selectedDestination: Int,
    onDestinationClick: (Int) -> Unit,
    modifier: Modifier = Modifier,
    threadColor: Color = MaterialTheme.colorScheme.primary,
    pendingProposalsCount: Int = 0
) {
    // Icônes sur mesure Axonys (plus de pictogrammes Material génériques).
    // Cinq entrées : Réglages en accès direct (17/12), centre par tap avatar.
    val destinations = listOf(
        BottomNavItem(0, AxonysIconOverview, "Aujourd’hui"),
        BottomNavItem(1, AxonysIconSpark, "Axonys"),
        BottomNavItem(2, AxonysIconFocus, "Priorités"),
        BottomNavItem(3, AxonysIconDecisions, "Décisions", pendingProposalsCount),
        BottomNavItem(4, AxonysIconTune, "Réglages")
    )

    // Barre flottante translucide (retour opérateur : la NavigationBar
    // Material pleine largeur fait datée) : marges latérales, coins très
    // arrondis, ombre douce ; l'indicateur actif est un point lumineux sous
    // l'icône, le libellé ne s'affiche que pour la destination courante.
    Box(
        modifier = modifier
            .fillMaxWidth()
            // Inset système : sans elle, la barre flottante descend sous la
            // zone de navigation gestuelle et le libellé actif est coupé.
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(30.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.92f),
            shadowElevation = 10.dp,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 62.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                destinations.forEach { item ->
                    val selected = selectedDestination == item.index
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 62.dp)
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                this.selected = selected
                                contentDescription = if ((item.badgeCount ?: 0) > 0) {
                                    "${item.label}, ${item.badgeCount} en attente"
                                } else {
                                    item.label
                                }
                            }
                            .clickable { onDestinationClick(item.index) }
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        NavIconWithBadge(
                            item.icon,
                            item.badgeCount,
                            if (selected) threadColor else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        // Libellé toujours visible (audit UI v14) : la destination
                        // ne se devine plus à la seule icône, sélectionnée ou non.
                        Box(modifier = Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                            Text(
                                item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) threadColor
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(5.dp)
                                .background(
                                    if (selected) threadColor else androidx.compose.ui.graphics.Color.Transparent,
                                    CircleShape
                                )
                        )
                    }
                }
            }
        }
    }
}

private data class BottomNavItem(
    val index: Int,
    val icon: androidx.compose.ui.graphics.vector.ImageVector,
    val label: String,
    val badgeCount: Int? = null
)

