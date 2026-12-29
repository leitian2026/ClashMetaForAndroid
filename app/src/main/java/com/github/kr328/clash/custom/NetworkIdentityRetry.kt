package com.github.kr328.clash.custom

import com.github.kr328.clash.util.withClash
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** CUSTOM (CUSTOM.md #168): the home page came to the front; the service retries only a failed lookup. */
fun CoroutineScope.retryFailedNetworkIdentity() {
    launch {
        try {
            withClash { retryNetworkIdentity(false) }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // the next time the page is opened asks again
        }
    }
}
