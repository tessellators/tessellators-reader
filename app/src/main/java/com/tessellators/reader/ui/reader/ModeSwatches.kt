package com.tessellators.reader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tessellators.reader.R

/** Paper and ink of a page mode, for showing it as a small sample. */
private val PageMode.sample get() = when (this) {
    PageMode.Original -> Color.White to Color(0xFF15151F)
    PageMode.Paper -> Color(0xFFF4ECD8) to Color(0xFF2A241B)
    PageMode.Dark -> Color(0xFF121212) to Color(0xFFF2F2F2)
    PageMode.Calm -> Color.Black to Color(0xFFD8CFC0)
}

/** Every mode shown as what it does to a page. A null option means following the system. */
@Composable
fun <T> ModeSwatches(
    options: List<T>, selected: T, mode: (T) -> PageMode?, label: (T) -> Int, onSelect: (T) -> Unit, modifier: Modifier = Modifier,
) {
    Row(modifier.fillMaxWidth().selectableGroup(), Arrangement.spacedBy(4.dp)) {
        options.forEach { option ->
            val chosen = option == selected
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .selectable(chosen, role = Role.RadioButton) { onSelect(option) }
                    .padding(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Sample(mode(option), chosen)
                Text(
                    stringResource(label(option)),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (chosen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun Sample(mode: PageMode?, chosen: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val (paper, ink) = (mode ?: PageMode.Original).sample
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .background(paper)
            .border(if (chosen) 2.5.dp else 1.dp, if (chosen) scheme.primary else scheme.outlineVariant, shape)
            .clearAndSetSemantics {},
        Alignment.Center,
    ) {
        if (mode == null) {
            // Half light, half dark.
            Box(Modifier.fillMaxSize().drawBehind {
                drawPath(
                    Path().apply { moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close() },
                    PageMode.Dark.sample.first,
                )
            }.border(if (chosen) 2.5.dp else 1.dp, if (chosen) scheme.primary else scheme.outlineVariant, shape))
        } else {
            Text(stringResource(R.string.mode_sample), color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}
