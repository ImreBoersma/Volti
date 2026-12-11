package nl.imreboersma.volti.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import kotlinx.coroutines.launch
import nl.imreboersma.volti.R
import nl.imreboersma.volti.data.ToolChoice
import nl.imreboersma.volti.data.ToolbarTool
import nl.imreboersma.volti.data.moved
import nl.imreboersma.volti.ui.components.Space
import nl.imreboersma.volti.ui.components.VoltiIcons
import nl.imreboersma.volti.ui.components.cardRow

private val ToolbarTool.label
    get() = when (this) {
        ToolbarTool.PEN -> R.string.pen
        ToolbarTool.HIGHLIGHTER -> R.string.highlighter
        ToolbarTool.TEXT -> R.string.text
        ToolbarTool.SYMBOLS -> R.string.symbols
        ToolbarTool.ERASER -> R.string.eraser
        ToolbarTool.UNDO -> R.string.undo
    }

/**
 * The tools of the toolbar (#119). I show or hide each one, and move it one place up or down with buttons, not by
 * a drag: I set it once, and buttons work with TalkBack and a keyboard. Done is not in the list: it is always last.
 * [onChange] gets a change, not a list, so that it applies to the tools as they are stored.
 */
internal fun LazyListScope.toolItems(
    tools: List<ToolChoice>,
    onChange: ((List<ToolChoice>) -> List<ToolChoice>) -> Unit,
) {
    item {
        Text(
            stringResource(R.string.toolbar_tools),
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.padding(start = Space.s4, top = Space.s4, bottom = Space.s2).semantics { heading() },
        )
    }
    itemsIndexed(tools, key = { _, item -> item.tool }) { i, choice ->
        val tool = choice.tool
        ToolRow(
            choice,
            stringResource(R.string.tool_position, i + 1, tools.size),
            onShow = { shown -> onChange { now -> now.map { if (it.tool == tool) it.copy(shown = shown) else it } } },
            onUp = { onChange { it.moved(tool, -1) } }.takeIf { i > 0 },
            onDown = { onChange { it.moved(tool, 1) } }.takeIf { i < tools.lastIndex },
            modifier = Modifier.cardRow(first = i == 0, last = i == tools.lastIndex),
        )
    }
    item {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space.s4, vertical = Space.s2),
        ) {
            Text(
                stringResource(R.string.toolbar_tools_detail),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = { onChange { ToolbarTool.of(null) } }) {
                Text(stringResource(R.string.standard_toolbar))
            }
        }
    }
}

/**
 * A tool: its name and a switch (the name toggles too), then up and down. Up is off for the first tool, down for the
 * last. The arrows say the [position] of the tool, so TalkBack tells where it went. When an arrow goes off under my
 * finger or the keyboard, the other arrow gets the focus.
 */
@Composable
private fun ToolRow(
    choice: ToolChoice,
    position: String,
    onShow: (Boolean) -> Unit,
    onUp: (() -> Unit)?,
    onDown: (() -> Unit)?,
    modifier: Modifier = Modifier,
) {
    val name = stringResource(choice.tool.label)
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .weight(1f)
                .toggleable(value = choice.shown, role = Role.Switch, onValueChange = onShow)
                .padding(vertical = Space.s3),
        ) {
            Text(name, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = choice.shown, onCheckedChange = null)
        }
        val up = remember { FocusRequester() }
        val down = remember { FocusRequester() }
        Arrow(onUp, up, down, position, Modifier.padding(start = Space.s2)) {
            Icon(VoltiIcons.ArrowUp, contentDescription = stringResource(R.string.move_tool_up, name))
        }
        Arrow(onDown, down, up, position) {
            Icon(VoltiIcons.ArrowDown, contentDescription = stringResource(R.string.move_tool_down, name))
        }
    }
}

/** An arrow of [ToolRow]. It is off without [onMove]. When it goes off while it has the focus, [other] gets it. */
@Composable
private fun Arrow(
    onMove: (() -> Unit)?,
    self: FocusRequester,
    other: FocusRequester,
    position: String,
    modifier: Modifier = Modifier,
    icon: @Composable () -> Unit,
) {
    val move by rememberUpdatedState(onMove)
    var had by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    IconButton(
        onClick = { onMove?.invoke() },
        enabled = onMove != null,
        modifier = modifier
            .focusRequester(self)
            .onFocusChanged {
                if (it.isFocused) {
                    had = true
                } else {
                    if (had && move == null) scope.launch { other.requestFocus() }
                    had = false
                }
            }
            .semantics { stateDescription = position },
        content = icon,
    )
}
