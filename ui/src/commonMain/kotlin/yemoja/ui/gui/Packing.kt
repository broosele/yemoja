package yemoja.ui.gui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import yemoja.data.ItemSet
import yemoja.logic.PackingList
import yemoja.logic.Types
import yemoja.logic.Universe
import yemoja.logic.packingListOf

/*
 * The Gear tab's packing list: gear sets ticked, and what they come to together.
 *
 * See ../../../../../../gui/doc.md — `GUI-60`.
 */

/** What the Gear tab's last subtab is called, short enough to fit beside the two types. */
internal const val PACKING: String = "Packing"

/** What the view under it is headed, which is what the document is headed too. */
internal const val PACKING_LIST: String = PackingList.TITLE

/**
 * The ids of [ticked] in the order the logbook keeps its sets, which is the order they are listed in.
 *
 * Ticking is a set rather than a sequence, so the list does not change with the order of the
 * clicks. An id the logbook no longer holds is dropped.
 */
internal fun packedOf(set: ItemSet, ticked: Set<String>): List<String> =
    entriesOf(set, Types.GEAR_SET).map { it.id }.filter { it in ticked }

/** The logbook's gear sets, each with a box ticking it onto the packing list. */
@Composable
internal fun PackingSets(set: ItemSet, kept: Kept, modifier: Modifier = Modifier) {
    val sets = remember(set, LocalChanger.current.edition) { entriesOf(set, Types.GEAR_SET) }
    if (sets.isEmpty()) {
        Text(
            text = "No gear sets yet.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.outline,
            modifier = Modifier.padding(GAP),
        )
        return
    }
    Column(modifier = modifier.padding(GAP)) {
        for (gearSet in sets) {
            val ticked = gearSet.id in kept.packed
            val toggle = { kept.packed = if (ticked) kept.packed - gearSet.id else kept.packed + gearSet.id }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().clickable(onClick = toggle),
            ) {
                Checkbox(checked = ticked, onCheckedChange = { toggle() })
                Text(gearSet.title, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

/**
 * What the ticked sets come to together, and a button writing it to a PDF.
 *
 * [save] is the platform's dialog, and absent where it cannot ask, which greys the button.
 * Without [scrolls] the view is as tall as it needs to be, for a page that scrolls it with more.
 */
@Composable
internal fun PackingView(
    universe: Universe,
    kept: Kept,
    save: ((asking: String, kind: FileKind, named: (Named) -> Unit) -> Unit)?,
    scrolls: Boolean = true,
) {
    val set = universe.logbook
    val edition = LocalChanger.current.edition
    val ids = remember(set, edition, kept.packed) { packedOf(set, kept.packed) }
    val list = remember(set, edition, ids) { packingListOf(ids.mapNotNull { set[it] }) }
    var said by remember { mutableStateOf<String?>(null) }
    var writing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Column(
        verticalArrangement = Arrangement.spacedBy(HALF),
        modifier = Modifier.fillMaxWidth()
            .then(if (scrolls) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(GAP),
    ) {
        Text(PACKING_LIST, style = MaterialTheme.typography.headlineSmall)
        if (ids.isEmpty()) {
            Text(
                text = "Tick the sets to pack.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.outline,
            )
            return@Column
        }
        Text(list.sets.joinToString(", "), style = MaterialTheme.typography.bodySmall)
        for (group in list.groups) {
            group.category?.let {
                Text(it, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = HALF))
            }
            for (line in group.lines) Text(line.said, style = MaterialTheme.typography.bodyMedium)
        }
        Text(
            text = list.totals,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(top = HALF),
        )
        Button(
            enabled = save != null && !writing,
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
            Text("Export to PDF")
        }
        said?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}
