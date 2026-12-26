package app.androidrik.rikkahub.ui.components.richtext

import android.os.Build
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.TextToolbarStatus
import app.androidrik.ai.ui.normalizeQuotedSelection
import me.rerere.bettertext.text.BetterSelectionTextToolbar

internal enum class SelectionMenuAction(val titleRes: Int) {
    COPY(android.R.string.copy),
    QUOTE(0),
    PASTE(android.R.string.paste),
    CUT(android.R.string.cut),
    SELECT_ALL(android.R.string.selectAll),
    AUTOFILL(android.R.string.autofill),
}

internal data class SelectionMenuItem(
    val action: SelectionMenuAction,
    val label: String,
)

internal fun selectionMenuUpdate(
    previous: List<SelectionMenuItem>,
    labels: Map<SelectionMenuAction, String>,
): List<SelectionMenuItem>? = SelectionMenuAction.entries.mapNotNull { action ->
    labels[action]?.let { SelectionMenuItem(action, it) }
}.takeUnless { it == previous }

internal fun buildSelectionMenuLabels(
    actions: Map<SelectionMenuAction, (() -> Unit)?>,
    quoteLabel: String,
    sdkInt: Int = Build.VERSION.SDK_INT,
    resolveLabel: (Int) -> String,
): Map<SelectionMenuAction, String> = buildMap {
    actions.forEach { (action, callback) ->
        if (callback == null) return@forEach
        if (action == SelectionMenuAction.AUTOFILL && sdkInt < Build.VERSION_CODES.O_MR1) {
            return@forEach
        }
        put(
            action,
            if (action == SelectionMenuAction.QUOTE) quoteLabel else resolveLabel(action.titleRes),
        )
    }
}

internal fun extractQuoteAndClearSelection(
    selectedText: String?,
    clearSelection: () -> Unit,
    onQuote: (String) -> Unit,
) {
    val quote = selectedText?.let { normalizeQuotedSelection(it) }
    clearSelection()
    quote?.let(onQuote)
}

internal class QuoteTextToolbar(
    private val view: View,
    initialQuoteLabel: String,
) : BetterSelectionTextToolbar {
    private var actionMode: ActionMode? = null
    private var rect = Rect.Zero
    private var actions = emptyMap<SelectionMenuAction, (() -> Unit)?>()

    var quoteLabel: String = initialQuoteLabel
        set(value) {
            if (field == value) return
            field = value
            actionMode?.invalidate()
        }

    override val status: TextToolbarStatus
        get() = if (actionMode == null) TextToolbarStatus.Hidden else TextToolbarStatus.Shown

    internal fun currentMenuLabels(
        resolveLabel: (Int) -> String,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ): Map<SelectionMenuAction, String> = buildSelectionMenuLabels(
        actions = actions,
        quoteLabel = quoteLabel,
        sdkInt = sdkInt,
        resolveLabel = resolveLabel,
    )

    private val callback = object : ActionMode.Callback2() {
        private var items = emptyList<SelectionMenuItem>()

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            items = emptyList()
            return onPrepareActionMode(mode, menu)
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            val labels = currentMenuLabels(view.context::getString)
            items = selectionMenuUpdate(items, labels) ?: return false
            menu.clear()
            items.forEach { (action, label) ->
                menu.add(Menu.NONE, action.ordinal, action.ordinal, label)
                    .setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
            }
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val action = SelectionMenuAction.entries.getOrNull(item.itemId) ?: return false
            val callback = actions[action] ?: return false
            callback()
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            if (actionMode === mode) actionMode = null
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
            outRect.set(rect.left.toInt(), rect.top.toInt(), rect.right.toInt(), rect.bottom.toInt())
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
    ) = showMenu(rect, onCopyRequested, null, onPasteRequested, onCutRequested, onSelectAllRequested, null)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) = showMenu(rect, onCopyRequested, null, onPasteRequested, onCutRequested, onSelectAllRequested, onAutofillRequested)

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onQuoteRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?,
    ) {
        this.rect = rect
        actions = mapOf(
            SelectionMenuAction.COPY to onCopyRequested,
            SelectionMenuAction.QUOTE to onQuoteRequested,
            SelectionMenuAction.PASTE to onPasteRequested,
            SelectionMenuAction.CUT to onCutRequested,
            SelectionMenuAction.SELECT_ALL to onSelectAllRequested,
            SelectionMenuAction.AUTOFILL to onAutofillRequested,
        )
        val mode = actionMode
        if (mode == null) {
            actionMode = view.startActionMode(callback, ActionMode.TYPE_FLOATING)
        } else {
            mode.invalidate()
            mode.invalidateContentRect()
        }
    }

    override fun hide() {
        val mode = actionMode
        actionMode = null
        actions = emptyMap()
        mode?.finish()
    }
}
