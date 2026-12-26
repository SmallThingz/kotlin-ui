package smallthingz.ui.control

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ListView
import smallthingz.ui.components.NativeColorScheme
import smallthingz.ui.components.NativeSettingsRow

data class DownloadRow(val id: Long, val title: String, val status: String, val enabled: Boolean = true)
data class DownloadAnchor(val id: Long, val offsetPx: Int)

/** Keep the anchor in host state across recreation. An empty snapshot can represent loading. */
class ControlDownloads(
    context: Context,
    private val colors: NativeColorScheme,
    host: ControlHost,
    restored: DownloadAnchor? = null,
) : ListView(context), AutoCloseable {
    private var closed = false
    private var pending = restored
    private var rows = emptyList<DownloadRow>()
    private val entries = object : BaseAdapter() {
        override fun hasStableIds() = true
        override fun areAllItemsEnabled() = false
        override fun isEnabled(position: Int) = rows[position].enabled
        override fun getCount() = rows.size
        override fun getItem(position: Int) = rows[position]
        override fun getItemId(position: Int) = getItem(position).id

        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val row = convertView as? NativeSettingsRow ?: NativeSettingsRow(context, colors.settingsControls)
            val item = getItem(position)
            row.bind(item.title, item.status)
            row.isEnabled = item.enabled
            return row
        }
    }

    init {
        divider = null
        filterTouchesWhenObscured = true
        adapter = entries
        setOnItemClickListener { _, _, position, id ->
            if (rows.getOrNull(position)?.let { it.id == id && it.enabled } == true) host.download(id)
        }
    }

    fun anchor(): DownloadAnchor? {
        pending?.let { return it }
        val first = getChildAt(0) ?: return null
        val item = rows.getOrNull(firstVisiblePosition) ?: return null
        return DownloadAnchor(item.id, first.top - listPaddingTop)
    }

    fun bind(items: List<DownloadRow>) {
        check(!closed)
        if (items == rows) return
        require(items.distinctBy { it.id }.size == items.size)
        pending = anchor()
        rows = items.toList()
        entries.notifyDataSetChanged()
    }

    override fun close() {
        if (closed) return
        closed = true
        onItemClickListener = null
        adapter = null
        rows = emptyList()
        pending = null
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        // ListView reconciles stable IDs during layout and may override an earlier selection.
        super.onLayout(changed, l, t, r, b)
        val target = pending
        if (target != null && rows.isNotEmpty() && b > t && r > l) {
            val index = rows.indexOfFirst { it.id == target.id }
            pending = null
            if (index >= 0 && anchor() != target) {
                setSelectionFromTop(index, target.offsetPx)
                layoutChildren()
            }
        }
    }
}
