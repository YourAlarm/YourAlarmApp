package app.youralarm

import androidx.annotation.StringRes
import androidx.appcompat.app.AppCompatActivity
import app.youralarm.data.SettingsRepository
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal fun AppCompatActivity.withRegionalHolidayDisclaimer(onAccepted: () -> Unit) {
    val settings = SettingsRepository(this)
    confirmFeatureDisclaimer(
        settings.regionalHolidayDataDisclaimerAccepted,
        R.string.regional_holiday_data_disclaimer_message,
        { settings.regionalHolidayDataDisclaimerAccepted = true },
        onAccepted
    )
}

internal fun AppCompatActivity.withWebhookDisclaimer(onAccepted: () -> Unit) {
    val settings = SettingsRepository(this)
    confirmFeatureDisclaimer(
        settings.webhookDisclaimerAccepted,
        R.string.webhook_disclaimer_message,
        { settings.webhookDisclaimerAccepted = true },
        onAccepted
    )
}

private fun AppCompatActivity.confirmFeatureDisclaimer(
    accepted: Boolean,
    @StringRes message: Int,
    saveAcceptance: () -> Unit,
    onAccepted: () -> Unit
) {
    if (accepted) {
        onAccepted()
        return
    }

    MaterialAlertDialogBuilder(this)
        .setTitle(R.string.disclaimer_title)
        .setMessage(message)
        .setNegativeButton(R.string.disclaimer_reject, null)
        .setPositiveButton(R.string.disclaimer_accept) { _, _ ->
            saveAcceptance()
            onAccepted()
        }
        .show()
}
