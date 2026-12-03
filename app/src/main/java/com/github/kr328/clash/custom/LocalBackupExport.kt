package com.github.kr328.clash.custom

import android.content.Context
import com.github.kr328.clash.design.R as DesignR
import com.github.kr328.clash.design.custom.BackupDesign

// CUSTOM (CUSTOM.md #17): the password question of "export backup to file". Runs only after the user taps the
// entry; nothing in the background.
internal object LocalBackupExport {
    /**
     * Asks for the backup password, twice (the text is shown as typed, but a typo would lock the file for good).
     * Returns null when the user cancelled, "" for an export without encryption (both fields left empty), or the
     * password. Two different texts show the dialog again.
     */
    suspend fun askPassword(context: Context, design: BackupDesign): String? {
        val title = context.getString(DesignR.string.local_backup_export_title)
        val message = context.getString(DesignR.string.local_backup_export_message)
        var shown = message

        while (true) {
            val values = design.form(
                title,
                shown,
                listOf(
                    BackupDesign.Field(context.getString(DesignR.string.local_backup_password), ""),
                    BackupDesign.Field(context.getString(DesignR.string.local_backup_password_again), ""),
                ),
            ) ?: return null

            if (values[0] == values[1]) return values[0]

            shown = context.getString(DesignR.string.local_backup_password_mismatch) + "\n\n" + message
        }
    }
}
