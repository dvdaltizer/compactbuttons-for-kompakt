package app.kompaktkeys

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle

/** Manifest meta-data an app sets to "app" to keep the buttons for itself: a reader that turns pages with them (Books). */
private const val KEYS_META = "app.kompaktkeys.keys"
/** Manifest meta-data an app sets to "media" so a plain volume press steps the media volume while it's in front. */
private const val VOLUME_META = "app.kompaktkeys.volume"

/**
 * What apps ask of Buttons in their manifests, read once per app: the service looks on every key press. [forget] drops
 * an app that's been installed again or updated, so a new tag counts at once.
 */
class AppAsks(private val context: Context) {
    private val read = HashMap<String, Bundle>()

    /** Whether [pkg] keeps the buttons for itself: they're left alone in it, whatever's set (`app.kompaktkeys.keys`). */
    fun keepsKeys(pkg: String?) = meta(pkg)?.getString(KEYS_META) == "app"

    /** Whether a plain volume press steps the media volume while [pkg] is in front (`app.kompaktkeys.volume`). */
    fun wantsMedia(pkg: String?) = meta(pkg)?.getString(VOLUME_META) == "media"

    fun forget(pkg: String) { read.remove(pkg) }

    // An app that sets nothing is kept as an empty bundle, so it isn't looked up again on the next press.
    private fun meta(pkg: String?): Bundle? = pkg?.let {
        read.getOrPut(it) {
            runCatching { context.packageManager.getApplicationInfo(it, PackageManager.GET_META_DATA).metaData }.getOrNull() ?: Bundle.EMPTY
        }
    }
}
