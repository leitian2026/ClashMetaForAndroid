package com.github.kr328.clash.design.custom

import android.app.Activity
import android.graphics.Color
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Switch
import android.widget.Toast
import com.github.kr328.clash.common.custom.ProxyIpCountryText
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpHistory
import com.github.kr328.clash.common.custom.ProxyIpResultText
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyIpSourceAutoTarget
import com.github.kr328.clash.common.custom.ProxyIpSourceTargetFollow
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.Design
import com.github.kr328.clash.design.R
import com.github.kr328.clash.service.model.Profile
import android.content.res.ColorStateList
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** CUSTOM #180: choose a subscription, target profile, countries and application mode. */
class ProxyIpSourceDesign(
    context: android.content.Context,
    initialSources: List<Profile>,
    initialTargets: List<Profile>,
) : Design<ProxyIpSourceDesign.Request>(context) {
    sealed class Request {
        data class SelectSource(val profile: Profile) : Request()
        data class SelectTarget(val profile: Profile) : Request()
        data object SelectTargetAuto : Request()
        data object OpenTargetPicker : Request()
        data class ConfirmAutoSwitch(val profile: Profile) : Request()
        data object DeclineAutoSwitch : Request()
        data class Save(val rule: ProxyIpSourceRule) : Request()
        data class SetEnabled(val enabled: Boolean) : Request()
        data class RunNow(val rule: ProxyIpSourceRule) : Request()
        data class Restore(val rule: ProxyIpSourceRule) : Request()
        data class Preview(val rule: ProxyIpSourceRule) : Request()
        data class DeleteRule(val rule: ProxyIpSourceRule, val restore: Boolean) : Request()
        data class ClearHistory(val targetUuid: String) : Request() // CUSTOM #180: empty the write history
        data class LoadIpCounts(val sourceUuid: String) : Request() // CUSTOM #180: per-country IP counts for a country picker
        data class ResolveIpCounts(val sourceUuid: String) : Request() // CUSTOM #180: the picker's 解析域名 button
        data object RefreshAutoNode : Request()
        data object ChooseFollowGroup : Request()
        data class FollowGroupChanged(val group: String) : Request()
    }

    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(16))
    }
    private val enabledSwitch = Switch(context).apply {
        text = context.getString(R.string.proxy_ip_source_enabled)
    }
    private val sourceButton = actionButton(R.string.proxy_ip_source_choose_source)
    private val sourceUpdatedText = TextView(context).apply {
        textSize = 15f
        setPadding(0, dp(4), 0, dp(8))
    }
    private val targetButton = actionButton(R.string.proxy_ip_source_choose_target)
    private val modeButton = actionButton(R.string.proxy_ip_source_mode_hosts)
    private val domainInput = EditText(context).apply {
        hint = context.getString(R.string.proxy_ip_source_domain)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSingleLine(true)
    }
    private val hostsKeyButton = actionButton(R.string.proxy_ip_source_choose_hosts_key)
    private val followGroupButton = actionButton(R.string.proxy_ip_source_follow_group_all)
    private val applyPortCheck = CheckBox(context).apply {
        setText(R.string.proxy_ip_source_apply_port)
    }
    private val reachCheckCheck = CheckBox(context).apply { // CUSTOM #180: off by default
        setText(R.string.proxy_ip_source_reach_check)
    }
    private val countInput = EditText(context).apply {
        hint = context.getString(R.string.proxy_ip_source_count)
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine(true)
        setText("1")
    }
    private val countryRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val nodeRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val runButton = actionButton(R.string.proxy_ip_source_preview_apply).apply {
        setOnClickListener {
            val rule = currentRule
            if (rule == null) {
                Toast.makeText(context, R.string.proxy_ip_source_save_first, Toast.LENGTH_SHORT).show()
            } else requests.trySend(Request.Preview(rule))
        }
    }
    private val restoreButton = actionButton(R.string.proxy_ip_source_restore).apply {
        setOnClickListener {
            val rule = currentRule
            if (rule == null) {
                Toast.makeText(context, R.string.proxy_ip_source_save_first, Toast.LENGTH_SHORT).show()
            } else {
                MaterialAlertDialogBuilder(context)
                    .setMessage(R.string.proxy_ip_source_restore_confirm)
                    .setPositiveButton(R.string.proxy_ip_source_restore) { _, _ -> requests.trySend(Request.Restore(rule)) }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }
    private val deleteButton = actionButton(R.string.proxy_ip_source_delete_rule).apply {
        val red = ContextCompat.getColor(context, R.color.custom_notice_red) // CUSTOM #180: the dangerous one looks different
        setTextColor(red)
        strokeColor = ColorStateList.valueOf(red)
        setOnClickListener {
            val rule = currentRule
            if (rule == null) {
                Toast.makeText(context, R.string.proxy_ip_source_save_first, Toast.LENGTH_SHORT).show()
            } else {
                MaterialAlertDialogBuilder(context)
                    .setMessage(R.string.proxy_ip_source_delete_message)
                    .setPositiveButton(R.string.proxy_ip_source_delete_restore) { _, _ ->
                        requests.trySend(Request.DeleteRule(rule, true))
                    }
                    .setNeutralButton(R.string.proxy_ip_source_delete_only) { _, _ ->
                        requests.trySend(Request.DeleteRule(rule, false))
                    }
                    .setNegativeButton(R.string.cancel, null).show()
            }
        }
    }
    // CUSTOM #180: the status card at the top (ProxyIpStatusCard) and the hosts-mode node rows (ProxyIpHostsNodeRows)
    private val status = ProxyIpStatusCard(context) {
        ProxyIpHistoryDialog.show(context, currentRule?.targetUuid) { requests.trySend(Request.ClearHistory(it)) }
    }
    private val ipCounts = ProxyIpCountsGate(context, { requests.trySend(Request.LoadIpCounts(it)) }, { requests.trySend(Request.ResolveIpCounts(it)) }) { source?.uuid?.toString() } // CUSTOM #180
    private val backupRows = ProxyIpBackupRows(context, ipCounts::ask, ipCounts::resolve, { sourceScan?.nodes.orEmpty() }) { } // CUSTOM #180
    private val hostsNodeRows = ProxyIpHostsNodeRows(context, nodeRows, ipCounts::ask, ipCounts::resolve) { renderNodes() }
    private val modeCaption = caption(R.string.proxy_ip_source_caption_mode)
    private val keyCaption = caption(R.string.proxy_ip_source_caption_key)
    private val groupCaption = caption(R.string.proxy_ip_source_caption_group)
    private val countriesSection = section(R.string.proxy_ip_source_countries_section)

    private val writtenText = TextView(context).apply {
        textSize = 12f
        setTextColor(Color.GRAY)
        setPadding(0, 0, 0, dp(8))
        visibility = View.GONE
    }

    private var source: Profile? = null
    private var target: Profile? = null
    private var targetFollowing = false
    private var targetHolding = false
    private var savedKey = ""
    private var switchDialog: android.app.Dialog? = null
    private var targetPickerBusy = false
    private var sources: List<Profile> = initialSources
    private var targets: List<Profile> = initialTargets
    private var sourceScan: ProxyServerScanner.Result? = null
    private var targetScan: ProxyServerScanner.Result? = null
    private var hostsKeys: List<ProxyHostsKeyScanner.Key> = emptyList()
    private val selectedNodeCountries = LinkedHashMap<String, String>()
    private val nodeCountrySelections = LinkedHashMap<String, Set<String>>()
    private var currentRule: ProxyIpSourceRule? = null
    private var suppressRuleInvalidation = false
    private var mode = ProxyIpSourceRule.Mode.Hosts
    private var hostsAutoTarget = false
    private var followGroup = ""
    private var autoNodeText = ""
    private val selectedCountries = LinkedHashSet<String>()
    private val selectedNodes = LinkedHashSet<String>()

    override val root: View
        get() = content

    init {
        content.addView(
            LinearLayout(context).apply {
                gravity = Gravity.CENTER_VERTICAL
                orientation = LinearLayout.HORIZONTAL
                setPadding(dp(12), surface.insets.top + dp(4), dp(16), dp(8))
                addView(TextView(context).apply {
                    text = "‹"
                    textSize = 32f
                    gravity = Gravity.CENTER
                    setOnClickListener { (context as? Activity)?.finish() }
                }, LinearLayout.LayoutParams(dp(44), dp(48)))
                addView(TextView(context).apply {
                    setText(R.string.proxy_ip_source_title)
                    textSize = 20f
                })
            },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT),
        )

        enabledSwitch.setOnCheckedChangeListener { _, checked ->
            requests.trySend(Request.SetEnabled(checked))
        }
        sourceButton.setOnClickListener { chooseProfile(sources, R.string.proxy_ip_source_choose_source) {
            requests.trySend(Request.SelectSource(it))
        } }
        targetButton.setOnClickListener { chooseTarget() }
        modeButton.setOnClickListener { chooseMode() }
        domainInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                hostsKeyButton.text = s?.toString()?.takeIf { it.isNotBlank() }
                    ?: context.getString(R.string.proxy_ip_source_choose_hosts_key)
                if (!suppressRuleInvalidation) currentRule = currentRule?.copy(lastResult = "")
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        hostsKeyButton.setOnClickListener { // CUSTOM #180: a picker (auto / the target's hosts keys / manual input), not a toggle
            ProxyIpSourcePickers.chooseHostsKey(context, hostsKeys, domainInput.text.toString(), hostsAutoTarget,
                onAuto = {
                    hostsAutoTarget = true
                    domainInput.setText("") // a manual key is not the followed node's name
                    renderMode()
                    renderNodes()
                    requests.trySend(Request.RefreshAutoNode)
                },
                onSelected = { key ->
                    hostsAutoTarget = false
                    domainInput.setText(key)
                    renderMode()
                    renderNodes()
                })
        }
        followGroupButton.setOnClickListener { requests.trySend(Request.ChooseFollowGroup) }
        domainInput.setOnClickListener { ProxyIpSourcePickers.enterHostsKey(context, domainInput.text.toString()) { key ->
            domainInput.setText(key)
        } }

        val scroll = ScrollView(context)
        scroll.addView(body)
        content.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        body.addView(enabledSwitch, fullWidth())
        body.addView(note(R.string.proxy_ip_source_note))
        body.addView(status.view, fullWidth().apply { topMargin = dp(8) })
        body.addView(section(R.string.proxy_ip_source_source_section))
        body.addView(sourceButton, fullWidth())
        body.addView(sourceUpdatedText, fullWidth())
        body.addView(section(R.string.proxy_ip_source_target_section))
        body.addView(targetButton, fullWidth())
        body.addView(section(R.string.proxy_ip_source_mode_section))
        body.addView(modeCaption, fullWidth())
        body.addView(modeButton, fullWidth())
        body.addView(keyCaption, fullWidth())
        body.addView(hostsKeyButton, fullWidth())
        body.addView(groupCaption, fullWidth())
        body.addView(followGroupButton, fullWidth())
        body.addView(applyPortCheck, fullWidth())
        body.addView(reachCheckCheck, fullWidth())
        body.addView(domainInput, fullWidth())
        body.addView(section(R.string.proxy_ip_source_count_section))
        body.addView(countInput, fullWidth())
        body.addView(backupRows.view, fullWidth()) // CUSTOM #180
        body.addView(countriesSection)
        body.addView(countryRows, fullWidth())
        body.addView(section(R.string.proxy_ip_source_nodes_section))
        body.addView(nodeRows, fullWidth())
        body.addView(runButton, fullWidth())
        body.addView(restoreButton, fullWidth().apply { topMargin = dp(20) }) // apart from the harmless buttons above
        body.addView(deleteButton, fullWidth())
        body.addView(writtenText, fullWidth())

        content.addView(MaterialButton(context).apply {
            setText(R.string.proxy_ip_source_save)
            isAllCaps = false
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(8), dp(16), surface.insets.bottom + dp(12))
        })
        renderMode()
    }

    fun showEnabled(enabled: Boolean) {
        enabledSwitch.setOnCheckedChangeListener(null)
        enabledSwitch.isChecked = enabled
        enabledSwitch.setOnCheckedChangeListener { _, checked ->
            requests.trySend(Request.SetEnabled(checked))
        }
    }

    fun showSource(profile: Profile, scan: ProxyServerScanner.Result?) {
        if (source != null && source?.uuid != profile.uuid) {
            currentRule = currentRule?.copy(lastResult = "")
        }
        source = profile
        sourceScan = scan
        backupRows.refresh() // CUSTOM #180: a backup country the new source no longer has is marked
        sourceButton.text = profile.name
        if (currentRule?.sourceUuid != profile.uuid.toString()) selectedCountries.clear()
        renderCountries()
        status.message(
            if (scan == null) {
                context.getString(R.string.proxy_ip_source_scan_failed)
            } else {
                context.getString(R.string.proxy_ip_source_scan_summary, scan.nodes.size, scan.unreadable.size)
            },
        )
    }

    fun showSourceUpdatedAt(timestamp: Long) {
        if (timestamp <= 0L) {
            sourceUpdatedText.setText(R.string.proxy_ip_source_last_success_never)
            return
        }
        val now = System.currentTimeMillis()
        val text = context.getString(R.string.proxy_ip_source_last_success_age, ProxyIpResultText.age((now - timestamp).coerceAtLeast(0L)), ProxyIpHistory.clock(timestamp, now)) // same words as the write time
        if (sourceUpdatedText.text.toString() != text) sourceUpdatedText.text = text // minute tick: no redraw when unchanged
    }

    fun showTarget(
        profile: Profile,
        scan: ProxyServerScanner.Result?,
        rule: ProxyIpSourceRule?,
        keys: List<ProxyHostsKeyScanner.Key> = emptyList(),
    ) {
        val targetChanged = target != null && target?.uuid != profile.uuid
        hostsKeys = keys
        target = profile
        targetScan = scan
        currentRule = if (targetChanged) rule?.copy(lastResult = "") else rule
        hostsAutoTarget = rule?.hostsAutoTarget ?: false
        followGroup = rule?.followGroup.orEmpty()
        autoNodeText = ""
        renderTargetButton()
        if (rule == null) {
            mode = ProxyIpSourceRule.Mode.Hosts
            selectedCountries.clear()
            selectedNodes.clear()
            suppressRuleInvalidation = true
            domainInput.setText("")
            suppressRuleInvalidation = false
            countInput.setText("1")
            backupRows.set(emptyList())
            applyPortCheck.isChecked = false
            reachCheckCheck.isChecked = false
        } else {
            mode = rule.mode
            selectedCountries.clear()
            selectedCountries.addAll(rule.selectedCountries)
            selectedNodes.clear()
            selectedNodes.addAll(rule.serverNodeNames)
            nodeCountrySelections.clear()
            nodeCountrySelections.putAll(rule.nodeCountries)
            selectedNodeCountries.clear()
            selectedNodeCountries.putAll(rule.serverNodeCountries)
            suppressRuleInvalidation = true
            domainInput.setText(rule.hostsDomain)
            suppressRuleInvalidation = false
            countInput.setText(rule.countPerCountry.toString())
            backupRows.set(rule.backupCountries)
            applyPortCheck.isChecked = rule.applyPort
            reachCheckCheck.isChecked = rule.reachCheck
        }
        renderMode()
        renderCountries()
        renderNodes()
        savedKey = draftKey()
        showResult(currentRule?.lastResult.orEmpty(), currentRule?.lastAppliedAt ?: 0L)
        showWrittenIps(rule)
    }

    /** CUSTOM #180: lets the user pick the proxy group whose selection the automatic mode follows. */
    fun showFollowGroupChoices(names: List<String>) {
        val all = context.getString(R.string.proxy_ip_source_follow_group_all)
        if (names.isEmpty()) Toast.makeText(context, R.string.proxy_ip_source_follow_group_unavailable, Toast.LENGTH_SHORT).show()
        val groups = (names + followGroup).filter { it.isNotEmpty() }.distinct()
        val labels = listOf(if (followGroup.isEmpty()) "$all ✓" else all) +
            groups.map { if (it == followGroup) "$it ✓" else it }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_follow_group_title)
            .setItems(labels.toTypedArray()) { _, index ->
                followGroup = if (index == 0) "" else groups[index - 1]
                renderMode()
                requests.trySend(Request.FollowGroupChanged(followGroup))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    fun showAutoNode(text: String) {
        autoNodeText = text
        if (hostsAutoTarget) renderMode()
    }

    /** CUSTOM #180: the IPs of the last write, one per line in monospace; the ones that write added carry a "+". */
    fun showWrittenIps(rule: ProxyIpSourceRule?) {
        if (rule != null) currentRule = currentRule?.copy(history = rule.history, lastWrittenIps = rule.lastWrittenIps, pendingPort = rule.pendingPort, pendingPortSince = rule.pendingPortSince, lastBackups = rule.lastBackups, lastBackupNodes = rule.lastBackupNodes) // what the file holds now
        // CUSTOM #180: the written keys are countries in hosts mode and target node names in server mode; the backup marks follow them
        val marks = rule?.let { if (it.mode == ProxyIpSourceRule.Mode.Server) it.lastBackupNodes else it.lastBackups }.orEmpty()
        showWritten(ProxyIpHistoryStyle.written(context, rule?.lastWrittenIps.orEmpty(), rule?.history?.firstOrNull(), marks))
        status.refresh(currentRule) // its "newest change" line and the history row follow the history
    }

    /** CUSTOM #180: "清空" worked; the page's copy of the history is emptied too (the "+" marks go with it). */
    /** CUSTOM #180: the answer to [Request.LoadIpCounts]; opens the picker that asked. */
    fun showIpCounts(counts: Map<String, com.github.kr328.clash.common.custom.ProxyIpBackup.IpCount>) = ipCounts.deliver(counts)

    /** CUSTOM #180: the answer to [Request.ResolveIpCounts]; tells the user what is left and reopens the picker. */
    fun showIpCountsResolved(message: String) = ipCounts.deliverResolved(message)

    fun showHistoryCleared() {
        currentRule = currentRule?.copy(history = emptyList())
        showWrittenIps(currentRule)
        Toast.makeText(context, R.string.proxy_ip_history_cleared, Toast.LENGTH_SHORT).show()
    }

    fun showHistoryClearFailed() {
        Toast.makeText(context, R.string.proxy_ip_history_clear_failed, Toast.LENGTH_LONG).show()
    }

    fun showWritten(text: CharSequence) {
        writtenText.text = text
        writtenText.visibility = if (text.isBlank()) View.GONE else View.VISIBLE
    }

    fun showSaved(rule: ProxyIpSourceRule) {
        currentRule = rule
        savedKey = draftKey()
        status.message(R.string.proxy_ip_source_saved_pending)
        Toast.makeText(context, R.string.proxy_ip_source_saved_pending, Toast.LENGTH_SHORT).show()
    }

    fun showRunStarted() {
        status.message(R.string.proxy_ip_source_run_started)
        Toast.makeText(context, R.string.proxy_ip_source_run_started, Toast.LENGTH_SHORT).show()
    }

    fun showRestoreStarted() {
        status.message(R.string.proxy_ip_source_restore_started)
        Toast.makeText(context, R.string.proxy_ip_source_restore_started, Toast.LENGTH_SHORT).show()
    }
    fun showPreview(summary: String) {
        val canApply = summary.startsWith("预览结果")
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_preview_title)
            .setMessage(ProxyIpCountryText.decorate(summary))
            .setPositiveButton(if (canApply) R.string.proxy_ip_source_run_now else R.string.cancel) { _, _ ->
                if (canApply) currentRule?.let { requests.trySend(Request.RunNow(it)) }
            }
            .apply { if (canApply) setNegativeButton(R.string.cancel, null) }
            .show()
    }

    fun showRunFinished(result: String, lastAppliedAt: Long) {
        showResult(result, lastAppliedAt)
    }

    fun showRestoreFinished(result: String) {
        showResult(result, currentRule?.lastAppliedAt ?: 0L)
    }

    private fun showResult(result: String, lastAppliedAt: Long) {
        status.showResult(currentRule, result, lastAppliedAt) // CUSTOM #180: the same three lines as the home card
    }

    fun showRuleDeleted() {
        currentRule = null
        status.clearResult()
        status.renderRow(null)
        status.message(R.string.proxy_ip_source_deleted)
        Toast.makeText(context, R.string.proxy_ip_source_deleted, Toast.LENGTH_SHORT).show()
    }

    fun showDeleteFailed() {
        Toast.makeText(context, R.string.proxy_ip_source_delete_failed, Toast.LENGTH_LONG).show()
    }

    fun showSaveFailed() {
        Toast.makeText(context, R.string.proxy_ip_source_save_failed, Toast.LENGTH_LONG).show()
    }

    private fun chooseProfile(
        profiles: List<Profile>,
        title: Int,
        selected: (Profile) -> Unit,
    ) {
        if (profiles.isEmpty()) {
            Toast.makeText(context, R.string.proxy_ip_source_profile_empty, Toast.LENGTH_SHORT).show()
            return
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(title)
            .setItems(profiles.map { it.name }.toTypedArray()) { _, index -> selected(profiles[index]) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    /** CUSTOM #180: a tap re-reads the profile list first (one local query), the page then calls [showTargetChoices]. */
    private fun chooseTarget() {
        if (targetPickerBusy) return // a tap is already being served (reload + dialog)
        targetPickerBusy = true
        requests.trySend(Request.OpenTargetPicker)
    }

    /**
     * CUSTOM #180: the first entry follows the profile active on the profiles page; the rest pin one profile.
     * Profiles that already have a saved rule are marked (the background update rewrites every ruled target).
     */
    fun showTargetChoices(ruleTargetIds: Set<String>) {
        if (targets.isEmpty()) {
            targetPickerBusy = false
            Toast.makeText(context, R.string.proxy_ip_source_profile_empty, Toast.LENGTH_SHORT).show()
            return
        }
        val labels = arrayOf(context.getString(R.string.proxy_ip_source_target_auto)) + targets.map {
            if (it.uuid.toString() in ruleTargetIds) context.getString(R.string.proxy_ip_source_target_has_rule, it.name) else it.name
        }
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_choose_target)
            .setItems(labels) { _, index ->
                requests.trySend(if (index == 0) Request.SelectTargetAuto else Request.SelectTarget(targets[index - 1]))
            }
            .setNegativeButton(R.string.cancel, null)
            .setOnDismissListener { targetPickerBusy = false }
            .show()
    }

    /** CUSTOM #180: the load failed or nothing is shown: let the next tap through. */
    fun targetPickerFailed() {
        targetPickerBusy = false
    }

    /** CUSTOM #180: a fingerprint of the editable fields; compared only when an automatic switch is about to happen. */
    private fun draftKey(): String = ProxyIpSourceTargetFollow.draftKey(
        source?.uuid?.toString(), mode.name + (if (reachCheckCheck.isChecked) "+reach" else "") + "|" + backupRows.key(), selectedCountries, countInput.text.toString().trim(),
        domainInput.text.toString().trim(), hostsAutoTarget, followGroup, applyPortCheck.isChecked,
        selectedNodes, selectedNodeCountries, nodeCountrySelections,
    )

    fun hasUnsavedChanges(): Boolean = target != null && draftKey() != savedKey

    /** CUSTOM #180: asks before an automatic switch throws away unsaved edits; the answer comes back as a request. */
    fun askDiscardForAutoSwitch(profile: Profile) {
        switchDialog?.dismiss()
        switchDialog = MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_switch_title)
            .setMessage(context.getString(R.string.proxy_ip_source_switch_message, profile.name))
            .setPositiveButton(R.string.proxy_ip_source_switch_confirm) { _, _ -> requests.trySend(Request.ConfirmAutoSwitch(profile)) }
            .setNegativeButton(R.string.proxy_ip_source_switch_keep) { _, _ -> requests.trySend(Request.DeclineAutoSwitch) }
            .setOnCancelListener { requests.trySend(Request.DeclineAutoSwitch) }
            .show()
    }

    /** CUSTOM #180: page-only state (not saved); call before [showTarget] so the button label matches. */
    fun showTargetFollowing(following: Boolean, holding: Boolean = false) {
        targetFollowing = following
        targetHolding = holding
        renderTargetButton()
    }

    /** CUSTOM #180: the pickers use the fresh lists; the page content is left as it is. */
    fun updateProfiles(newSources: List<Profile>, newTargets: List<Profile>) {
        sources = newSources
        targets = newTargets
    }

    /** CUSTOM #180: the shown target no longer exists; nothing can be saved or run until another one is chosen. */
    fun showTargetMissing() {
        target = null
        targetScan = null
        currentRule = null
        hostsKeys = emptyList()
        hostsAutoTarget = false
        followGroup = ""
        autoNodeText = ""
        targetButton.setText(R.string.proxy_ip_source_choose_target)
        renderMode()
        renderNodes()
        savedKey = draftKey()
        status.message(R.string.proxy_ip_source_target_deleted)
        showWritten("")
    }

    private fun renderTargetButton() {
        val profile = target ?: return
        targetButton.text = when {
            targetFollowing && targetHolding ->
                context.getString(R.string.proxy_ip_source_target_auto_holding, profile.name)
            targetFollowing -> context.getString(R.string.proxy_ip_source_target_auto_named, profile.name)
            else -> profile.name
        }
    }

    private fun chooseMode() {
        val labels = arrayOf(
            context.getString(R.string.proxy_ip_source_mode_hosts),
            context.getString(R.string.proxy_ip_source_mode_server),
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_mode_section)
            .setItems(labels) { _, index ->
                mode = if (index == 0) ProxyIpSourceRule.Mode.Hosts else ProxyIpSourceRule.Mode.Server
                currentRule = currentRule?.copy(lastResult = "")
                renderMode()
                renderNodes()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun renderMode() {
        modeButton.setText(
            if (mode == ProxyIpSourceRule.Mode.Hosts) R.string.proxy_ip_source_mode_hosts
            else R.string.proxy_ip_source_mode_server,
        )
        hostsKeyButton.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts) View.VISIBLE else View.GONE
        hostsKeyButton.text = if (hostsAutoTarget) {
            "自动${autoNodeText.takeIf { it.isNotBlank() }?.let { "（$it）" } ?: ""}"
        } else domainInput.text.toString().trim().ifEmpty { context.getString(R.string.proxy_ip_source_choose_hosts_key) } // CUSTOM #180: manual mode shows the chosen key
        followGroupButton.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) View.VISIBLE else View.GONE
        followGroupButton.text = context.getString(
            R.string.proxy_ip_source_follow_group,
            followGroup.ifEmpty { context.getString(R.string.proxy_ip_source_follow_group_all) },
        )
        applyPortCheck.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts) View.VISIBLE else View.GONE
        domainInput.visibility = View.GONE
        countInput.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts) View.VISIBLE else View.GONE
        countryRows.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) View.GONE else View.VISIBLE
        nodeRows.visibility = if (mode == ProxyIpSourceRule.Mode.Server || (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget)) View.VISIBLE else View.GONE
        keyCaption.visibility = hostsKeyButton.visibility
        groupCaption.visibility = followGroupButton.visibility
        syncCountriesHeader()
    }

    /** CUSTOM #180: "选择国家" is only there while it has something under it. */
    private fun syncCountriesHeader() {
        countriesSection.visibility = if (countryRows.visibility == View.VISIBLE && countryRows.childCount > 0) View.VISIBLE else View.GONE
    }

    private fun renderCountries() {
        fillCountries()
        syncCountriesHeader()
    }

    private fun fillCountries() = ProxyIpCountryRows.fill(context, countryRows, sourceScan, selectedCountries) // CUSTOM #180: moved to ProxyIpCountryRows.kt

    private fun renderNodes() {
        nodeRows.removeAllViews()
        if (mode != ProxyIpSourceRule.Mode.Server && !(mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget)) return
        val scan = targetScan ?: return
        if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) {
            hostsNodeRows.render(scan, sourceScan?.nodes.orEmpty(), nodeCountrySelections, currentRule)
            return
        }
        val unknown = ArrayList<String>()
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name).countryCode
            val effectiveCountry = country ?: selectedNodeCountries[node.name]
            if (effectiveCountry == null) unknown += node.name
            nodeRows.addView(CheckBox(context).apply {
                text = context.getString(
                    R.string.proxy_ip_source_node_country,
                    node.name,
                    effectiveCountry?.let(ProxyIpCountryText::label) ?: context.getString(R.string.proxy_ip_source_select_country),
                )
                isChecked = node.name in selectedNodes
                setOnCheckedChangeListener { _, checked ->
                    if (checked) {
                        selectedNodes.add(node.name)
                        if (country == null && node.name !in selectedNodeCountries) {
                            ProxyIpSourcePickers.chooseCountry(context, null) { selectedNodeCountries[node.name] = it; renderNodes() }
                        }
                    } else selectedNodes.remove(node.name)
                }
                setOnLongClickListener {
                    ProxyIpSourcePickers.chooseCountry(context, effectiveCountry) {
                        selectedNodeCountries[node.name] = it
                        renderNodes()
                    }
                    true
                }
            })
        }
        if (unknown.isNotEmpty()) {
            nodeRows.addView(TextView(context).apply {
                text = context.getString(R.string.proxy_ip_source_unclassified, unknown.joinToString("、"))
                textSize = 13f
                setTextColor(Color.GRAY)
                isEnabled = false
            })
        }
    }

    private fun save() {
        val sourceProfile = source
        val targetProfile = target
        if (sourceProfile == null || targetProfile == null) {
            Toast.makeText(context, R.string.proxy_ip_source_choose_profiles_first, Toast.LENGTH_SHORT).show()
            return
        }
        val noCountry = if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) {
            nodeCountrySelections.values.none { it.isNotEmpty() } // CUSTOM #180: automatic mode needs a hand-picked node country
        } else selectedCountries.isEmpty()
        if (noCountry) {
            Toast.makeText(context, R.string.proxy_ip_source_need_country, Toast.LENGTH_SHORT).show()
            return
        }
        val domain = domainInput.text.toString().trim()
        if (mode == ProxyIpSourceRule.Mode.Hosts && domain.isBlank() && !hostsAutoTarget) {
            Toast.makeText(context, R.string.proxy_ip_source_need_domain, Toast.LENGTH_SHORT).show()
            return
        }
        if (mode == ProxyIpSourceRule.Mode.Server && selectedNodes.isEmpty()) {
            Toast.makeText(context, R.string.proxy_ip_source_need_nodes, Toast.LENGTH_SHORT).show()
            return
        }
        val base = currentRule?.takeIf { it.targetUuid == targetProfile.uuid.toString() }
            ?: ProxyIpSourceRule(sourceProfile.uuid.toString(), targetProfile.uuid.toString(), mode)
        val changed = base.sourceUuid != sourceProfile.uuid.toString() ||
            base.targetUuid != targetProfile.uuid.toString() || base.mode != mode ||
            (mode == ProxyIpSourceRule.Mode.Hosts && base.hostsDomain != domain)
        val rule = base.copy(
            lastResult = if (changed) "" else base.lastResult,
            sourceUuid = sourceProfile.uuid.toString(),
            targetUuid = targetProfile.uuid.toString(),
            mode = mode,
            selectedCountries = selectedCountries.toList(),
            countPerCountry = countInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1,
            hostsDomain = if (mode == ProxyIpSourceRule.Mode.Hosts) domain else "",
            hostsAutoTarget = mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget,
            followGroup = if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) followGroup else "",
            applyPort = mode == ProxyIpSourceRule.Mode.Hosts && applyPortCheck.isChecked,
            reachCheck = reachCheckCheck.isChecked,
            backupCountries = backupRows.value,
            serverNodeNames = if (mode == ProxyIpSourceRule.Mode.Server) selectedNodes.toList() else emptyList(),
            serverNodeCountries = if (mode == ProxyIpSourceRule.Mode.Server) selectedNodeCountries.toMap() else emptyMap(),
            nodeCountries = if (mode == ProxyIpSourceRule.Mode.Hosts && hostsAutoTarget) nodeCountrySelections.toMap() else base.nodeCountries,
        )
        requests.trySend(Request.Save(rule))
    }

    private fun actionButton(text: Int) = MaterialButton(
        context, null, com.google.android.material.R.attr.materialButtonOutlinedStyle,
    ).apply {
        setText(text)
        isAllCaps = false
    }

    private fun section(text: Int) = TextView(context).apply {
        setText(text)
        textSize = 16f
        setPadding(0, dp(16), 0, dp(6))
    }

    private fun caption(text: Int) = TextView(context).apply {
        setText(text)
        textSize = 12f
        setTextColor(Color.GRAY)
        setPadding(dp(4), dp(8), 0, dp(2))
    }

    private fun note(text: Int) = TextView(context).apply {
        setText(text)
        textSize = 13f
        setTextColor(Color.GRAY)
        setPadding(0, 0, 0, dp(4))
    }

    private fun fullWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
    )

    private fun dp(value: Int): Int = (value * context.resources.displayMetrics.density).toInt()
}
