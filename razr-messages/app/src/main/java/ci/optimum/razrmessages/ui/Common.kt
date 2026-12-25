package ci.optimum.razrmessages.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import ci.optimum.razrmessages.core.SimLine
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@Composable
fun Avatar(title: String, size: Dp = 48.dp) {
    val initials = title.split(' ').filter { it.firstOrNull()?.isLetter() == true }.take(2).joinToString("") { it.take(1).uppercase() }
    Box(
        Modifier.size(size).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(16.dp))
            .clearAndSetSemantics { },
        Alignment.Center,
    ) {
        if (initials.isEmpty()) Icon(Icons.Filled.Person, null) else Text(initials, style = MaterialTheme.typography.titleMedium)
    }
}

fun shortDate(time: Long): String =
    if (DateUtils.isToday(time)) DateFormat.getTimeInstance(DateFormat.SHORT, Locale.FRANCE).format(Date(time))
    else DateFormat.getDateInstance(DateFormat.SHORT, Locale.FRANCE).format(Date(time))

fun longDate(time: Long): String = DateFormat.getDateInstance(DateFormat.FULL, Locale.FRANCE).format(Date(time))

fun hour(time: Long): String = DateFormat.getTimeInstance(DateFormat.SHORT, Locale.FRANCE).format(Date(time))

/** La SIM utilisée est toujours affichée avant l'envoi. */
@Composable
fun SimSelector(sims: List<SimLine>, chosen: Int?, onChoose: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val label = sims.firstOrNull { it.subId == chosen }?.label
        ?: if (sims.isEmpty()) "Aucune SIM active" else "Choisir la SIM"
    Box {
        TextButton(onClick = { open = true }, enabled = sims.isNotEmpty()) {
            Text(label)
            Icon(Icons.Filled.ArrowDropDown, null)
        }
        DropdownMenu(open, onDismissRequest = { open = false }) {
            sims.forEach { sim ->
                DropdownMenuItem(text = { Text(sim.label) }, onClick = { open = false; onChoose(sim.subId) })
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Annuler") } },
    )
}

/**
 * Champ fondé sur [TextFieldState] : aucune frappe perdue même si l'écran se redessine lentement.
 * [value] n'est réappliquée que lorsqu'elle change de l'extérieur (brouillon chargé, contact choisi).
 */
@Composable
fun rememberSyncedText(value: String, onChange: (String) -> Unit): TextFieldState {
    val state = rememberTextFieldState(value)
    val known = remember { mutableStateOf(value) }
    val callback by rememberUpdatedState(onChange)
    LaunchedEffect(value) {
        if (value != known.value) {
            known.value = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != known.value) {
                known.value = it
                callback(it)
            }
        }
    }
    return state
}
