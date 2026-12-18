package com.github.kr328.clash.design.custom

import android.content.Context
import android.content.DialogInterface
import android.view.View
import androidx.core.widget.doOnTextChanged
import androidx.recyclerview.widget.SimpleItemAnimator
import com.github.kr328.clash.core.custom.IpHistory
import com.github.kr328.clash.core.model.ConnectionItem
import com.github.kr328.clash.core.model.ConnectionSnapshot
import com.github.kr328.clash.core.util.CountryFlag
import com.github.kr328.clash.design.Design
import com.github.kr328.clash.design.R
import com.github.kr328.clash.design.databinding.DesignConnectionsBinding
import com.github.kr328.clash.design.util.applyFrom
import com.github.kr328.clash.design.util.applyLinearAdapter
import com.github.kr328.clash.design.util.layoutInflater
import com.github.kr328.clash.design.util.patchDataSet
import com.github.kr328.clash.design.util.root
import com.github.kr328.clash.design.util.toBytesString
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

// CUSTOM (CUSTOM.md #8, #10): the connections page and the IP switch history dialog.
class ConnectionsDesign(context: Context) : Design<ConnectionsDesign.Request>(context) {
    sealed class Request {
        object Refresh : Request()
        object OpenHistory : Request()
        object ToggleSort : Request() // CUSTOM #15
        object CloseAll : Request() // CUSTOM #15

        data class Open(val item: ConnectionItem) : Request()
    }

    private val binding = DesignConnectionsBinding
        .inflate(context.layoutInflater, context.root, false)
    private val adapter = ConnectionAdapter(context) {
        requests.trySend(Request.Open(it))
    }

    override val root: View
        get() = binding.root

    // CUSTOM #15: what the user asked to see; read by the activity for every query
    @Volatile
    var filter: String = ""
        private set

    @Volatile
    var sortByTraffic: Boolean = false
        private set

    fun request(request: Request) {
        requests.trySend(request)
    }

    // CUSTOM #15: flips between "newest first" and "most traffic first"
    fun toggleSort() {
        sortByTraffic = !sortByTraffic

        binding.connectionsSortView.setText(
            if (sortByTraffic) R.string.connections_sort_traffic else R.string.connections_sort_time
        )
    }

    // CUSTOM #15
    suspend fun confirmCloseAll(): Boolean {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean> { ctx ->
                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.connections_close_all)
                    .setMessage(R.string.connections_close_all_message)
                    .setPositiveButton(R.string.ok) { _, _ -> ctx.resume(true) }
                    .setNegativeButton(R.string.cancel) { _, _ -> }
                    .show()
                    .setOnDismissListener { if (!ctx.isCompleted) ctx.resume(false) }
            }
        }
    }

    /** [error] is non-null only when querying or parsing the connection snapshot failed. */
    suspend fun patch(snapshot: ConnectionSnapshot?, running: Boolean, error: String? = null) {
        val items = snapshot?.items ?: emptyList()

        adapter.patchDataSet(adapter::items, items, false, ConnectionItem::id)

        val searching = filter.isNotBlank()

        val summary = when {
            !running -> context.getString(R.string.connections_not_running)
            error != null -> context.getString(R.string.connections_error, error)
            snapshot == null || snapshot.total == 0 -> context.getString(R.string.connections_empty)
            searching && snapshot.matched == 0 -> context.getString(R.string.connections_no_match)
            else -> {
                val up = items.sumOf { it.upload }.toBytesString()
                val down = items.sumOf { it.download }.toBytesString()

                when {
                    searching -> context.getString(
                        R.string.connections_summary_filtered,
                        snapshot.matched,
                        snapshot.total,
                        up,
                        down,
                    )
                    snapshot.total > items.size -> context.getString(
                        if (sortByTraffic) R.string.connections_summary_more_traffic
                        else R.string.connections_summary_more,
                        snapshot.total,
                        items.size,
                        up,
                        down,
                    )
                    else -> context.getString(R.string.connections_summary, snapshot.total, up, down)
                }
            }
        }

        withContext(Dispatchers.Main) {
            // CUSTOM #15: no write (and no relayout) when the text did not change
            if (binding.connectionsSummaryView.text.toString() != summary) {
                binding.connectionsSummaryView.text = summary
            }
        }
    }

    /** Shows the details of a connection; true when the user chose to close it. */
    suspend fun showDetail(item: ConnectionItem): Boolean {
        return withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Boolean> { ctx ->
                val copies = ConnectionCopy.entries(context, item)
                val builder = MaterialAlertDialogBuilder(context)
                    .setTitle(ConnectionText.target(item))
                    .setMessage(ConnectionText.detail(context, item))
                    .setPositiveButton(R.string.connection_close) { _, _ -> ctx.resume(true) }
                    .setNegativeButton(R.string.close) { _, _ -> }

                if (copies.isNotEmpty()) builder.setNeutralButton(R.string.connection_copy, null)

                val dialog = builder.show()

                dialog.setOnDismissListener { if (!ctx.isCompleted) ctx.resume(false) }

                // set after show(): this way "copy" does not close the detail
                if (copies.isNotEmpty()) {
                    dialog.getButton(DialogInterface.BUTTON_NEUTRAL).setOnClickListener {
                        ConnectionCopy.choose(context, copies)
                    }
                }
            }
        }
    }

    /** Shows the recent switches of the node IP in use, newest first. */
    suspend fun showHistory() {
        val result = withContext(Dispatchers.IO) {
            val file = context.filesDir.resolve("custom").resolve("ip_history.json")
            if (!file.exists()) {
                Pair(emptyList<com.github.kr328.clash.core.custom.IpHistoryEntry>(), null as String?)
            } else {
                try {
                    Pair(IpHistory.parse(file.readText()).asReversed(), null as String?)
                } catch (e: Exception) {
                    Pair(null, e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName)
                }
            }
        }
        val entries = result.first
        val error = result.second

        withContext(Dispatchers.Main) {
            val builder = MaterialAlertDialogBuilder(context)
                .setTitle(R.string.ip_history_title)
                .setPositiveButton(R.string.close, null)

            when {
                error != null -> builder.setMessage(context.getString(R.string.connections_error, error))
                entries.isNullOrEmpty() -> builder.setMessage(R.string.ip_history_empty)
                else -> {
                    val lines = entries.map {
                        val flag = CountryFlag.of(it.country)
                        val address = if (flag.isEmpty()) it.ip else "$flag ${it.ip}"

                        "${ConnectionText.time(context, it.t, "MM-dd HH:mm:ss")}  $address · ${it.node}"
                    }
                    builder.setItems((listOf(context.getString(R.string.ip_history_note)) + lines).toTypedArray(), null)
                }
            }

            builder.show()
        }
    }

    init {
        binding.self = this

        binding.activityBarLayout.applyFrom(context)

        // CUSTOM #15: every change of the search text asks the core again (cheap, local call)
        binding.connectionsSearchView.doOnTextChanged { text, _, _, _ ->
            filter = text?.toString()?.trim().orEmpty()

            requests.trySend(Request.Refresh)
        }

        binding.recyclerList.applyLinearAdapter(context, adapter)
        // rows change on every refresh (traffic): no fade animation for that
        (binding.recyclerList.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false
    }
}
