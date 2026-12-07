package com.github.kr328.clash.service.custom

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import com.github.kr328.clash.common.compat.pendingIntentFlags
import com.github.kr328.clash.common.constants.Intents
import com.github.kr328.clash.common.custom.UpdateRetryPolicy
import com.github.kr328.clash.common.util.componentName
import com.github.kr328.clash.common.util.setUUID
import com.github.kr328.clash.service.ProfileReceiver
import com.github.kr328.clash.service.data.Imported

/**
 * CUSTOM #53: retry of a failed automatic subscription update. The same one-shot, non-waking alarm the normal schedule uses
 * is set again, with the retry number as an extra of its intent: the number survives a killed process, and the next
 * normal schedule (success, restart, manual update) replaces the intent without the extra, so it counts from zero again.
 * Nothing is stored in a file, nothing polls, and at most [UpdateRetryPolicy.MAX_RETRIES] retries follow one failure.
 */
internal object UpdateRetry {
    const val EXTRA_ATTEMPT = "custom_update_retry_attempt"

    /** Schedules the next retry after the failure of try number [attempt] (0 = the scheduled or manual one); false when none is left. */
    fun afterFailure(context: Context, imported: Imported, attempt: Int): Boolean {
        val next = attempt + 1
        val delay = UpdateRetryPolicy.delayMs(next, imported.interval) ?: return false
        // Must equal ProfileReceiver.pendingIntentOf (request code 0, same action, component and uuid) so this replaces the profile's alarm.
        val intent = Intent(Intents.ACTION_PROFILE_REQUEST_UPDATE)
            .setComponent(ProfileReceiver::class.componentName)
            .setUUID(imported.uuid)
            .putExtra(EXTRA_ATTEMPT, next)
        val pending = PendingIntent.getBroadcast(context, 0, intent, pendingIntentFlags(PendingIntent.FLAG_UPDATE_CURRENT))
        val alarms = context.getSystemService<AlarmManager>() ?: return false
        alarms.cancel(pending)
        alarms.set(AlarmManager.RTC, System.currentTimeMillis() + delay, pending)
        return true
    }
}
