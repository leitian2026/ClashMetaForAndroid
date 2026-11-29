package com.github.kr328.clash.design.custom

import android.app.Activity
import android.graphics.Color
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.github.kr328.clash.common.custom.ProxyCountryMatcher
import com.github.kr328.clash.common.custom.ProxyIpSourceRule
import com.github.kr328.clash.common.custom.ProxyHostsKeyScanner
import com.github.kr328.clash.common.custom.ProxyServerScanner
import com.github.kr328.clash.design.Design
import com.github.kr328.clash.design.R
import com.github.kr328.clash.service.model.Profile
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** CUSTOM #180: choose a subscription, target profile, countries and application mode. */
class ProxyIpSourceDesign(
    context: android.content.Context,
    private val sources: List<Profile>,
    private val targets: List<Profile>,
) : Design<ProxyIpSourceDesign.Request>(context) {
    sealed class Request {
        data class SelectSource(val profile: Profile) : Request()
        data class SelectTarget(val profile: Profile) : Request()
        data class Save(val rule: ProxyIpSourceRule) : Request()
    }

    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val body = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(16), dp(8), dp(16), dp(16))
    }
    private val sourceButton = actionButton(R.string.proxy_ip_source_choose_source)
    private val targetButton = actionButton(R.string.proxy_ip_source_choose_target)
    private val modeButton = actionButton(R.string.proxy_ip_source_mode_hosts)
    private val domainInput = EditText(context).apply {
        hint = context.getString(R.string.proxy_ip_source_domain)
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        setSingleLine(true)
    }
    private val hostsKeyButton = actionButton(R.string.proxy_ip_source_choose_hosts_key)\n    private val countInput = EditText(context).apply {
        hint = context.getString(R.string.proxy_ip_source_count)
        inputType = InputType.TYPE_CLASS_NUMBER
        setSingleLine(true)
        setText("1")
    }
    private val countryRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val nodeRows = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
    private val statusText = TextView(context).apply {
        textSize = 13f
        setTextColor(Color.GRAY)
        setPadding(0, dp(8), 0, dp(8))
    }

    private var source: Profile? = null
    private var target: Profile? = null
    private var sourceScan: ProxyServerScanner.Result? = null
    private var targetScan: ProxyServerScanner.Result? = null\n    private var hostsKeys: List<ProxyHostsKeyScanner.Key> = emptyList()\n    private val selectedNodeCountries = LinkedHashMap<String, String>()
    private var currentRule: ProxyIpSourceRule? = null
    private var mode = ProxyIpSourceRule.Mode.Hosts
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

        sourceButton.setOnClickListener { chooseProfile(sources, R.string.proxy_ip_source_choose_source) {
            requests.trySend(Request.SelectSource(it))
        } }
        targetButton.setOnClickListener { chooseProfile(targets, R.string.proxy_ip_source_choose_target) {
            requests.trySend(Request.SelectTarget(it))
        } }
        modeButton.setOnClickListener { chooseMode() }\n        hostsKeyButton.setOnClickListener {\n            ProxyIpSourcePickers.chooseHostsKey(context, hostsKeys, domainInput.text.toString()) { key ->\n                domainInput.setText(key)\n                hostsKeyButton.text = key\n            }\n        }\n        domainInput.setOnClickListener { ProxyIpSourcePickers.enterHostsKey(context, domainInput.text.toString()) { key ->\n            domainInput.setText(key)\n            hostsKeyButton.text = key\n        } }

        val scroll = ScrollView(context)
        scroll.addView(body)
        content.addView(scroll, LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))

        body.addView(note(R.string.proxy_ip_source_note))
        body.addView(section(R.string.proxy_ip_source_source_section))
        body.addView(sourceButton, fullWidth())
        body.addView(section(R.string.proxy_ip_source_target_section))
        body.addView(targetButton, fullWidth())
        body.addView(section(R.string.proxy_ip_source_mode_section))
        body.addView(modeButton, fullWidth())
        body.addView(hostsKeyButton, fullWidth())\n        body.addView(domainInput, fullWidth())
        body.addView(section(R.string.proxy_ip_source_count_section))
        body.addView(countInput, fullWidth())
        body.addView(section(R.string.proxy_ip_source_countries_section))
        body.addView(countryRows, fullWidth())
        body.addView(section(R.string.proxy_ip_source_nodes_section))
        body.addView(nodeRows, fullWidth())
        body.addView(statusText, fullWidth())

        content.addView(MaterialButton(context).apply {
            setText(R.string.proxy_ip_source_save)
            isAllCaps = false
            setOnClickListener { save() }
        }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(16), dp(8), dp(16), surface.insets.bottom + dp(12))
        })
        renderMode()
    }

    fun showSource(profile: Profile, scan: ProxyServerScanner.Result?) {
        source = profile
        sourceScan = scan
        sourceButton.text = profile.name
        if (currentRule?.sourceUuid != profile.uuid.toString()) selectedCountries.clear()
        renderCountries()
        statusText.text = if (scan == null) {
            context.getString(R.string.proxy_ip_source_scan_failed)
        } else {
            context.getString(
                R.string.proxy_ip_source_scan_summary,
                scan.nodes.size,
                scan.unreadable.size,
            )
        }
    }

    fun showTarget(\n        profile: Profile,\n        scan: ProxyServerScanner.Result?,\n        rule: ProxyIpSourceRule?,\n        keys: List<ProxyHostsKeyScanner.Key> = emptyList(),\n    ) {\n        hostsKeys = keys
        target = profile
        targetScan = scan
        currentRule = rule
        targetButton.text = profile.name
        if (rule == null) {
            mode = ProxyIpSourceRule.Mode.Hosts
            selectedCountries.clear()
            selectedNodes.clear()
            domainInput.setText("")
            countInput.setText("1")
        } else {
            mode = rule.mode
            selectedCountries.clear()
            selectedCountries.addAll(rule.selectedCountries)
            selectedNodes.clear()
            selectedNodes.addAll(rule.serverNodeNames)
            domainInput.setText(rule.hostsDomain)
            countInput.setText(rule.countPerCountry.toString())
        }
        renderMode()
        renderCountries()
        renderNodes()
        rule?.lastResult?.takeIf { it.isNotBlank() }?.let { statusText.text = it }
    }

    fun showSaved(rule: ProxyIpSourceRule) {
        currentRule = rule
        statusText.text = rule.lastResult
        Toast.makeText(context, R.string.proxy_ip_source_saved, Toast.LENGTH_SHORT).show()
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

    private fun chooseMode() {
        val labels = arrayOf(
            context.getString(R.string.proxy_ip_source_mode_hosts),
            context.getString(R.string.proxy_ip_source_mode_server),
        )
        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.proxy_ip_source_mode_section)
            .setItems(labels) { _, index ->
                mode = if (index == 0) ProxyIpSourceRule.Mode.Hosts else ProxyIpSourceRule.Mode.Server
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
        hostsKeyButton.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts) View.VISIBLE else View.GONE\n        domainInput.visibility = View.GONE
        countInput.visibility = if (mode == ProxyIpSourceRule.Mode.Hosts) View.VISIBLE else View.GONE
        nodeRows.visibility = if (mode == ProxyIpSourceRule.Mode.Server) View.VISIBLE else View.GONE
    }

    private fun renderCountries() {
        countryRows.removeAllViews()
        val scan = sourceScan ?: return
        val counts = LinkedHashMap<String, Int>()
        val unknown = ArrayList<String>()
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name).countryCode
            if (country == null) unknown += node.name
            else counts[country] = (counts[country] ?: 0) + 1
        }
        counts.forEach { (code, count) ->
            countryRows.addView(CheckBox(context).apply {
                text = context.getString(R.string.proxy_ip_source_country_count, code, count)
                isChecked = code in selectedCountries
                setOnCheckedChangeListener { _, checked ->
                    if (checked) selectedCountries.add(code) else selectedCountries.remove(code)
                }
            })
        }
        if (unknown.isNotEmpty()) {
            countryRows.addView(TextView(context).apply {
                text = context.getString(R.string.proxy_ip_source_unclassified, unknown.joinToString("、"))
                textSize = 13f
                setTextColor(Color.GRAY)
                isEnabled = false
            })
        }
    }

    private fun renderNodes() {
        nodeRows.removeAllViews()
        if (mode != ProxyIpSourceRule.Mode.Server) return
        val scan = targetScan ?: return
        val unknown = ArrayList<String>()
        scan.nodes.forEach { node ->
            val country = ProxyCountryMatcher.match(node.name).countryCode
            val effectiveCountry = country ?: selectedNodeCountries[node.name]
            if (effectiveCountry == null) unknown += node.name
            nodeRows.addView(CheckBox(context).apply {
                text = context.getString(
                    R.string.proxy_ip_source_node_country,
                    node.name,
                    effectiveCountry ?: context.getString(R.string.proxy_ip_source_select_country),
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
        if (selectedCountries.isEmpty()) {
            Toast.makeText(context, R.string.proxy_ip_source_need_country, Toast.LENGTH_SHORT).show()
            return
        }
        val domain = domainInput.text.toString().trim()
        if (mode == ProxyIpSourceRule.Mode.Hosts && domain.isBlank()) {
            Toast.makeText(context, R.string.proxy_ip_source_need_domain, Toast.LENGTH_SHORT).show()
            return
        }
        if (mode == ProxyIpSourceRule.Mode.Server && selectedNodes.isEmpty()) {
            Toast.makeText(context, R.string.proxy_ip_source_need_nodes, Toast.LENGTH_SHORT).show()
            return
        }
        val base = currentRule?.takeIf { it.targetUuid == targetProfile.uuid.toString() }
            ?: ProxyIpSourceRule(sourceProfile.uuid.toString(), targetProfile.uuid.toString(), mode)
        val rule = base.copy(
            sourceUuid = sourceProfile.uuid.toString(),
            targetUuid = targetProfile.uuid.toString(),
            mode = mode,
            selectedCountries = selectedCountries.toList(),
            countPerCountry = countInput.text.toString().toIntOrNull()?.coerceAtLeast(1) ?: 1,
            hostsDomain = if (mode == ProxyIpSourceRule.Mode.Hosts) domain else "",
            serverNodeNames = if (mode == ProxyIpSourceRule.Mode.Server) selectedNodes.toList() else emptyList(),\n            serverNodeCountries = if (mode == ProxyIpSourceRule.Mode.Server) selectedNodeCountries.toMap() else emptyMap(),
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
