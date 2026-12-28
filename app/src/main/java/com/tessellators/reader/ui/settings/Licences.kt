package com.tessellators.reader.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tessellators.reader.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The licences of everything the app ships. The build copies the texts from the repository into the assets. */
private enum class ShippedLicence(@get:StringRes val title: Int, @get:StringRes val parts: Int, val file: String) {
    Apache(R.string.licence_apache, R.string.licence_apache_parts, "LICENSE"),
    Bsd(R.string.licence_bsd, R.string.licence_bsd_parts, "protobuf-BSD-3-Clause.txt"),
    Bsd2(R.string.licence_bsd2, R.string.licence_bsd2_parts, "commonmark-BSD-2-Clause.txt"),
    Ofl(R.string.licence_ofl, R.string.licence_ofl_parts, "Inter-OFL-1.1.txt"),
}

@Composable
internal fun LicencesScreen(onBack: () -> Unit) {
    val assets = LocalContext.current.assets
    val texts by produceState(emptyMap<ShippedLicence, List<String>>()) {
        value = withContext(Dispatchers.IO) {
            ShippedLicence.entries.associateWith { licence ->
                paragraphs(assets.open("licences/${licence.file}").bufferedReader().use { it.readText() })
            }
        }
    }
    SettingsPage(stringResource(R.string.about_licences), onBack) {
        val bottom = WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom).asPaddingValues().calculateBottomPadding()
        LazyColumn(contentPadding = PaddingValues(start = 24.dp, end = 24.dp, bottom = bottom + 24.dp)) {
            texts.forEach { (licence, paragraphs) ->
                item {
                    Text(
                        stringResource(licence.title),
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(top = 24.dp).semantics { heading() },
                    )
                    Text(
                        stringResource(licence.parts),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                items(paragraphs) {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
            }
        }
    }
}

/** Licence files are wrapped for a wide terminal. Joins the lines of a paragraph, so a phone can wrap them itself. */
internal fun paragraphs(text: String): List<String> = text.lines()
    // Rulers of dashes only separate paragraphs, as empty lines do.
    .map { line -> line.trim().takeUnless { it.all { c -> c == '-' } }.orEmpty() }
    .fold(mutableListOf(StringBuilder())) { all, line ->
        // A list item starts its own paragraph even without an empty line before it.
        if (line.isEmpty() || line.startsWith("* ")) all += StringBuilder()
        if (all.last().isNotEmpty()) all.last().append(' ')
        all.also { it.last().append(line) }
    }
    .map { it.toString() }
    .filter { it.isNotEmpty() }
