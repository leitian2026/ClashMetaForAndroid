package com.github.kr328.clash.design.custom

import android.content.Context
import com.github.kr328.clash.core.model.ErrorEntry
import com.github.kr328.clash.design.R
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CUSTOM (CUSTOM.md #21, not upstream): the text of the errors page. Four blocks, each only when it has
 * something: app crashes, node speed-test timeouts, failed connections (per node), other warnings and a
 * short block of folded lines.
 */
object ErrorsText {
    fun build(context: Context, report: ErrorsReport): String {
        val time = SimpleDateFormat("MM-dd HH:mm:ss", Locale.getDefault())
        val blocks = ArrayList<String>()

        // CUSTOM (CUSTOM.md #168): the last network identity result and any lookup error, available even when Clash is stopped.
        report.networkIdentity?.let { identity ->
            val lines = ArrayList<String>()
            // CUSTOM.md #21: every line says when it happened
            val checked = stamp(time, identity.checkedAt)
            val switched = stamp(time, identity.switchAt.takeIf { it > 0 } ?: identity.checkedAt)

            if (identity.error.isNotEmpty()) lines += checked + context.getString(
                R.string.network_identity_error_label, NetworkIdentityText.error(context, identity.error),
            )
            if (identity.error.isNotEmpty()) identity.diagnostic.lines().filter { it.isNotBlank() }.mapTo(lines) { "    $it" }
            if (identity.switchError.isNotEmpty()) lines += switched + context.getString(
                R.string.network_identity_error_switch, identity.switchError,
            )
            if (identity.switchMissing.isNotEmpty()) lines += switched + identity.switchMissing
            if (identity.switchResult.isNotEmpty()) lines += switched + context.getString(
                R.string.network_identity_switch_success, identity.switchResult,
            )
            if (identity.switchNotice.isNotEmpty()) lines += switched + identity.switchNotice
            if (identity.hasIdentity) lines += checked + context.getString(
                R.string.network_identity_current, NetworkIdentityText.location(identity),
            )
            if (lines.isNotEmpty()) blocks += section(context.getString(R.string.network_identity_section), lines)
        }

        // CUSTOM (CUSTOM.md #170): one on-demand, line-based summary; informational, not an issue count.
        report.subscriptionUpdate?.let { update ->
            blocks += context.getString(
                R.string.subscription_update_diff,
                update.addedLines,
                update.removedLines,
            )
        }

        // 1. the app itself
        val crashLines = ArrayList<String>()
        for (c in report.crashes) {
            crashLines += context.getString(
                R.string.errors_crash_head, time.format(Date(c.time)), c.process, c.thread, c.version,
            )
            crashLines += c.trace.trim().lines().take(TRACE_LINES).joinToString("\n") { "    $it" }
        }
        for (e in report.exits) {
            val kind = when (e.kind) {
                "native" -> R.string.errors_exit_native
                "anr" -> R.string.errors_exit_anr
                "lowmem" -> R.string.errors_exit_lowmem
                else -> R.string.errors_exit_init
            }
            crashLines += context.getString(
                R.string.errors_exit_item, time.format(Date(e.time)), e.process, context.getString(kind),
            )
            if (e.description.isNotEmpty()) crashLines += "    ${e.description}"
        }
        if (crashLines.isNotEmpty()) {
            blocks += section(context.getString(R.string.errors_section_crash, report.crashes.size + report.exits.size), crashLines)
        }

        // 2. nodes whose speed test timed out
        report.timeouts?.takeIf { it.isNotEmpty() }?.let { names ->
            val lines = ArrayList<String>()

            names.mapTo(lines) {
                stamp(time, report.timeoutAt[it] ?: 0L) + context.getString(R.string.errors_timeout_item, it)
            }

            // CUSTOM.md #24: how old the result is, and whether the network changed after it
            if (report.testedAt > 0) {
                lines += context.getString(R.string.errors_timeout_age, AgeText.testedAgo(context, report.testedAt))

                if (report.networkChangedAt > report.testedAt) lines += context.getString(R.string.errors_timeout_stale)
            }

            blocks += section(context.getString(R.string.errors_section_timeout, names.size), lines)
        }

        val items = report.snapshot?.items.orEmpty()

        // 3. failed connections, grouped by node (the node with the most failures first)
        val connects = items.filter { it.kind == "connect" }
        if (connects.isNotEmpty()) {
            val lines = ArrayList<String>()

            connects.groupBy { it.node }
                .entries.sortedByDescending { (_, list) -> list.sumOf { it.count } }
                .forEach { (node, list) ->
                    lines += context.getString(R.string.errors_node_head, node.ifEmpty { "?" }, list.sumOf { it.count })
                    list.forEach { lines += connectLines(context, time, it) }
                }

            blocks += section(
                context.getString(R.string.errors_section_connect, connects.sumOf { it.count }),
                lines,
            )
        }

        // 4. everything else the core complained about
        val others = items.filter { it.kind != "connect" }
        if (others.isNotEmpty()) {
            blocks += section(
                context.getString(R.string.errors_section_other, others.sumOf { it.count }),
                others.flatMap { otherLines(context, time, it) },
            )
        }

        // 5. lines the core only counted (no IPv6 on this network, cancelled connections)
        val folded = report.snapshot?.folded.orEmpty().filter { it.count > 0 }
        val foldedLines = ArrayList<String>()

        // CUSTOM.md #23: IPv6-only nodes cannot pass a speed test on a network without IPv6
        if (report.ipv6Skipped.isNotEmpty()) {
            foldedLines += context.getString(
                R.string.errors_fold_ipv6_nodes, report.ipv6Skipped.size, report.ipv6Skipped.joinToString("、") { stamp(time, report.timeoutAt[it] ?: 0L) + it },
            )
        }

        if (report.untested > 0) {
            foldedLines += context.getString(R.string.errors_fold_untested, report.untested)
        }

        folded.mapTo(foldedLines) {
            val label = if (it.kind == "noipv6") R.string.errors_fold_noipv6 else R.string.errors_fold_closed
            context.getString(label, it.count, time.format(Date(it.time)))
        }

        if (foldedLines.isNotEmpty()) {
            blocks += section(context.getString(R.string.errors_section_folded), foldedLines)
        }

        if (blocks.isEmpty()) {
            return if (report.running) {
                context.getString(R.string.errors_empty)
            } else {
                context.getString(R.string.errors_empty_not_running)
            }
        }

        if (!report.running) {
            blocks += context.getString(R.string.errors_not_running_note)
        }

        return blocks.joinToString("\n\n")
    }

    /** "MM-dd HH:mm:ss  " before a line, nothing when the time is unknown. */
    private fun stamp(time: SimpleDateFormat, at: Long): String = if (at > 0) time.format(Date(at)) + "  " else ""

    private fun section(title: String, lines: List<String>): String {
        return "■ $title\n" + lines.joinToString("\n")
    }

    private fun connectLines(context: Context, time: SimpleDateFormat, e: ErrorEntry): List<String> {
        val head = StringBuilder("    ").append(time.format(Date(e.time))).append("  ")
            .append(e.network).append(' ').append(e.dest.ifEmpty { "?" })

        if (e.rule.isNotEmpty()) head.append(context.getString(R.string.errors_rule, e.rule))
        if (e.count > 1) head.append(context.getString(R.string.errors_count, e.count))

        return listOf(head.toString(), "        " + reason(context, e))
    }

    private fun otherLines(context: Context, time: SimpleDateFormat, e: ErrorEntry): List<String> {
        val head = StringBuilder(time.format(Date(e.time))).append("  ")
            .append(context.getString(if (e.level == "error") R.string.errors_level_error else R.string.errors_level_warn))
            .append("  ").append(e.message)

        if (e.count > 1) head.append(context.getString(R.string.errors_count, e.count))

        return if (e.code == "other") {
            listOf(head.toString())
        } else {
            listOf(head.toString(), "    " + explain(context, e.code))
        }
    }

    private fun reason(context: Context, e: ErrorEntry): String {
        val explain = explain(context, e.code)

        return if (e.code == "other" || e.reason.isEmpty()) {
            context.getString(R.string.errors_reason, e.reason.ifEmpty { explain })
        } else {
            context.getString(R.string.errors_reason_raw, explain, e.reason)
        }
    }

    fun explain(context: Context, code: String): String { // also used by ConfigCheckText (CUSTOM.md #22)
        return context.getString(
            when (code) {
                "timeout" -> R.string.errors_code_timeout
                "refused" -> R.string.errors_code_refused
                "reset" -> R.string.errors_code_reset
                "eof" -> R.string.errors_code_eof
                "dns" -> R.string.errors_code_dns
                "network" -> R.string.errors_code_network
                "tls" -> R.string.errors_code_tls
                "auth" -> R.string.errors_code_auth
                "reject" -> R.string.errors_code_reject
                "echrejected" -> R.string.errors_code_echrejected
                else -> R.string.errors_code_other
            }
        )
    }

    private const val TRACE_LINES = 8
}
