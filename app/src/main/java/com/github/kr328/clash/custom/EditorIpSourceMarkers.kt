package com.github.kr328.clash.custom

import com.github.kr328.clash.common.custom.ProxyIpTextRewrite
import com.github.kr328.clash.design.custom.editor.EditorDesign

// CUSTOM #180: a config saved or applied in the editor carries no country-IP marker lines, so it can be copied to
// other profiles. The next country-IP run takes the hosts entry over again and writes its own markers.
internal fun EditorDesign.textWithoutIpSourceMarkers(): String {
    val text = currentText()
    val clean = ProxyIpTextRewrite.removeAllMarkerLines(text)
    if (clean != text) replaceText(clean) // one undo step, the page shows what is saved
    return clean
}
