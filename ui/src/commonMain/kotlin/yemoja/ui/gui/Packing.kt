package yemoja.ui.gui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yemoja.data.ItemSet
import yemoja.logic.PackingList
import yemoja.logic.Types
import yemoja.logic.Universe
import yemoja.logic.packingListOf

/*
 * A packing list: the gear sets chosen, what they come to together, and its export.
 *
 * See ../../../../../../gui/doc.md — `GUI-60`.
 */

/** What the view of several sets is headed, which is what the document is headed too. */
internal const val PACKING_LIST: String = PackingList.TITLE

/**
 * The ids of [chosen] in the order the logbook keeps its sets, which is the order they are listed in.
 *
 * Choosing is a set rather than a sequence, so the list does not change with the order of the
 * clicks. An id the logbook no longer holds is dropped.
 */
internal fun packedOf(set: ItemSet, chosen: Set<String>): List<String> =
    entriesOf(set, Types.GEAR_SET).map { it.id }.filter { it in chosen }

/**
 * Selection is what a list has chosen: the one its card acts on, and all of them where there are several.
 *
 * [many] is empty where one is chosen alone.
 */
internal class Selection(val chosen: String, val many: Set<String>)

/**
 * What a click on [clicked] chooses, in a list running in [order], where [anchor] was chosen and [many] with it.
 *
 * A plain click chooses one. With control held it adds or takes away one. With shift held it
 * chooses every entry from [anchor] to this one, and [anchor] stays chosen, so the next shift-click
 * reaches from the same place. These are the dive table's rules, `GUI-23`. Null where the click
 * changes nothing: a shift-click with nothing to reach from.
 */
internal fun selectionOf(
    order: List<String>,
    anchor: String?,
    many: Set<String>,
    clicked: String,
    shift: Boolean,
    control: Boolean,
): Selection? {
    if (shift && anchor != null) {
        val from = order.indexOf(anchor)
        val to = order.indexOf(clicked)
        if (from < 0 || to < 0) return null
        return Selection(anchor, order.subList(minOf(from, to), maxOf(from, to) + 1).toSet())
    }
    if (control) {
        val was = many.ifEmpty { setOfNotNull(anchor) }
        val now = if (clicked in was) was - clicked else was + clicked
        // One taken out of the selection is not the one the card goes on showing.
        val chosen = when {
            clicked in now || now.isEmpty() -> clicked
            anchor != null && anchor in now -> anchor
            else -> order.firstOrNull { it in now } ?: clicked
        }
        return Selection(chosen, now)
    }
    return Selection(clicked, emptySet())
}

/** What several sets come to together, on a card of its own, with [PackingExport] beneath. */
@Composable
internal fun PackingView(
    universe: Universe,
    ids: List<String>,
    save: ((asking: String, kind: FileKind, named: (Named) -> Unit) -> Unit)?,
) {
    val set = universe.logbook
    val edition = LocalChanger.current.edition
    val list = remember(set, edition, ids) { packingListOf(ids.mapNotNull { set[it] }) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(HALF),
            modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(GAP * 2),
        ) {
            Text(PACKING_LIST, style = MaterialTheme.typography.headlineSmall)
            HorizontalDivider()
            Text(list.sets.joinToString(", "), style = MaterialTheme.typography.bodySmall)
            if (list.assemblies.isNotEmpty()) {
                Text(
                    PackingList.ASSEMBLIES,
                    style = MaterialTheme.typography.titleSmall,
                    modifier = Modifier.padding(top = HALF),
                )
            }
            for (assembly in list.assemblies) {
                Text(
                    text = assembly.name,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = GAP * 2),
                )
                for (part in assembly.parts) {
                    Text(
                        text = part.said,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(start = GAP * 4),
                    )
                }
            }
            for (group in list.groups) {
                group.category?.let {
                    Text(it, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = HALF))
                }
                for (line in group.lines) {
                    Text(
                        text = line.said,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(start = if (group.category == null) 0.dp else GAP * 2),
                    )
                }
            }
            Text(
                text = list.totals,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(top = HALF),
            )
            list.excluding?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
            PackingExport(universe, ids, save)
        }
    }
}

/**
 * A button writing what the sets [ids] come to as a PDF packing list, and what became of it.
 *
 * [save] is the platform's dialog, and absent where it cannot ask, which greys the button.
 */
@Composable
internal fun ColumnScope.PackingExport(
    universe: Universe,
    ids: List<String>,
    save: ((asking: String, kind: FileKind, named: (Named) -> Unit) -> Unit)?,
) {
    var said by remember(ids) { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Button(
        enabled = save != null && !writing,
        modifier = Modifier.padding(top = GAP),
        onClick = {
            // Asked here rather than inside the writing, as the logbook's export is. `GUI-37`.
            save?.invoke("Export the packing list to PDF", FileKind.PDF) { to ->
                scope.launch {
                    writing = true
                    said = "Writing ${to.called}…"
                    said = withContext(Dispatchers.Default) {
                        try {
                            universe.packingListTo(to.path, ids)
                            to.written()
                            "Wrote the packing list to ${to.called}."
                        } catch (refused: Exception) {
                            "${to.called} could not be written: ${refused.message}"
                        }
                    }
                    writing = false
                }
            }
        },
    ) {
        Text("Export packing list")
    }
    said?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
}
