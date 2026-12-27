package com.tessellators.reader.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.tessellators.reader.BuildConfig
import com.tessellators.reader.R
import com.tessellators.reader.ui.theme.BrandMark

/** Pages of the project. The addresses are fixed here and never come from a server. */
enum class ProjectLink(@get:StringRes val label: Int, val address: String) {
    Source(R.string.about_source, "https://github.com/tessellators/tessellators-reader"),
    ReleaseNotes(R.string.about_releases, "https://github.com/tessellators/tessellators-reader/releases"),
    Privacy(R.string.about_privacy, "https://github.com/tessellators/tessellators-reader/blob/main/PRIVACY.md"),
    Licence(R.string.about_licence, "https://github.com/tessellators/tessellators-reader/blob/main/LICENSE"),
    Problem(R.string.about_problem, "https://github.com/tessellators/tessellators-reader/issues"),
}

@Composable
internal fun AboutRows(onLicences: () -> Unit) {
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BrandMark(40.dp)
        Column(Modifier.padding(start = 16.dp)) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleSmall)
            Text(
                stringResource(R.string.about_maker),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(R.string.version, BuildConfig.VERSION_NAME),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
    Text(
        stringResource(R.string.about_open_source),
        style = MaterialTheme.typography.bodyLarge,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
    ProjectLink.entries.forEach { link ->
        LinkRow(stringResource(link.label), external = true) { context.openInBrowser(link.address) }
    }
    LinkRow(stringResource(R.string.about_licences), external = false, onLicences)
    Text(
        stringResource(R.string.about_built_with),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
    )
}

/** [external] rows leave the app, which the arrow shows and a screen reader says. */
@Composable
private fun LinkRow(text: String, external: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(
                onClickLabel = if (external) stringResource(R.string.about_opens_browser) else null,
                role = Role.Button,
                onClick = onClick,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(vertical = 8.dp))
        if (external) {
            Icon(
                painterResource(R.drawable.ic_external), null,
                Modifier.padding(start = 16.dp).size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
