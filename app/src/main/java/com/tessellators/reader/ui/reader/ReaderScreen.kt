package com.tessellators.reader.ui.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.pdf.compose.PdfViewer
import androidx.pdf.compose.rememberPdfViewerState
import com.tessellators.reader.R

@Composable
fun ReaderScreen(
    fingerprint: String,
    viewModel: ReaderViewModel,
    onExit: () -> Unit,
) {
    LaunchedEffect(fingerprint) { viewModel.bind(fingerprint) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val s = state) {
        ReaderState.Loading -> OpeningScreen()
        ReaderState.Failed -> OpenFailedScreen(onBack = onExit)
        ReaderState.PasswordRequired -> CalmMessage(
            title = stringResource(R.string.password_title),
            body = stringResource(R.string.password_body),
            onBack = onExit,
        )
        is ReaderState.Ready -> {
            val viewerState = rememberPdfViewerState()
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .semantics { contentDescription = s.title }
            ) {
                PdfViewer(
                    pdfDocument = s.document,
                    state = viewerState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = WindowInsets.safeDrawing.asPaddingValues(),
                )
            }
        }
    }
}

@Composable
fun OpeningScreen() {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.Center,
    ) {
        val label = stringResource(R.string.loading)
        CircularProgressIndicator(
            modifier = Modifier.semantics { contentDescription = label },
            strokeWidth = 2.dp,
        )
    }
}

@Composable
fun OpenFailedScreen(onBack: () -> Unit) = CalmMessage(
    title = stringResource(R.string.error_title),
    body = stringResource(R.string.error_body),
    onBack = onBack,
)

@Composable
private fun CalmMessage(title: String, body: String, onBack: () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(WindowInsets.safeDrawing.asPaddingValues())
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.widthIn(max = 420.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Text(
                body,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(32.dp))
            OutlinedButton(onClick = onBack, modifier = Modifier.height(48.dp)) {
                Text(stringResource(R.string.error_back))
            }
        }
    }
}
