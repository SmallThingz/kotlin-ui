package app.smallthingz.bettermail

import android.os.Build
import android.view.View
import smallthingz.ui.components.NativeSettingsRow

/** Optional explicit permission action for manually configured LAN servers.
 * Never prompts on startup, public-account sign-in, sync, retry or send. */
internal fun MainActivity.withLocalMailAccess(form: View): View {
    if(Build.VERSION.SDK_INT<37)return form
    return column().apply {
        addView(form,-1,-2)
        addView(NativeSettingsRow(this@withLocalMailAccess,palette.settingsControls).apply {
            bind("Local network mail access",value="Only for local servers"){requestLocalMailPermission()}
        },-1,-2)
    }
}
