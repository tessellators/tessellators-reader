package com.tessellators.reader.doc

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import com.tessellators.reader.R
import java.io.File
import java.io.IOException

/**
 * Android has no setting for a default PDF app and no way for an app to ask for that role. The only
 * route is the system's own "Open with" question, so this brings it up with a PDF of ours.
 */
sealed interface DefaultPdfApp {
    data object Ours : DefaultPdfApp
    data object NotChosen : DefaultPdfApp
    data class Other(val packageName: String, val label: String) : DefaultPdfApp

    companion object {
        private fun intent(context: Context, file: File) = Intent(Intent.ACTION_VIEW)
            .setDataAndType(
                FileProvider.getUriForFile(context, "${context.packageName}.files", file, context.getString(R.string.guide_name)),
                "application/pdf",
            )
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)

        private fun guide(context: Context) = File(context.filesDir, "guide/guide.pdf")

        fun of(context: Context): DefaultPdfApp {
            val packages = context.packageManager
            val question = intent(context, guide(context))
            val handlers = packages.queryIntentActivities(question, PackageManager.MATCH_DEFAULT_ONLY)
            // While nothing is chosen this is the system's "Open with" screen, which is not among the handlers.
            val chosen = packages.resolveActivity(question, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            return when {
                chosen == context.packageName -> Ours
                chosen == null || handlers.none { it.activityInfo.packageName == chosen } -> NotChosen
                else -> Other(chosen, packages.getApplicationLabel(packages.getApplicationInfo(chosen, 0)).toString())
            }
        }

        /** Opens the question, or the page where the other app's default can be cleared first. */
        fun choose(activity: Activity) {
            val current = of(activity)
            if (current is Other) {
                activity.startActivity(
                    Intent(Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS, "package:${current.packageName}".toUri())
                )
                return
            }
            val file = guide(activity)
            // Written each time, so an app update also updates the guide.
            if (!file.parentFile!!.isDirectory && !file.parentFile!!.mkdirs()) throw IOException("No storage")
            activity.assets.open("guide.pdf").use { from -> file.outputStream().use(from::copyTo) }
            activity.startActivity(intent(activity, file))
        }
    }
}
