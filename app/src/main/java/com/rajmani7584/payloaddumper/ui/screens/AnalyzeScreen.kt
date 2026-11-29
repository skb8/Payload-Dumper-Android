package com.rajmani7584.payloaddumper.ui.screens

import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.rajmani7584.payloaddumper.MainActivity
import com.rajmani7584.payloaddumper.R
import com.rajmani7584.payloaddumper.model.OtaMetadataModel
import com.rajmani7584.payloaddumper.model.OtaMetadataState
import com.rajmani7584.payloaddumper.ui.components.components.Button
import com.rajmani7584.payloaddumper.ui.components.components.Scaffold
import com.rajmani7584.payloaddumper.ui.customviews.LoadingIndicator
import com.rajmani7584.payloaddumper.ui.customviews.ScreenTopBar

@Composable
fun AnalyzeScreen() {
    val model: OtaMetadataModel = viewModel(LocalActivity.current as MainActivity)
    val state by model.state.collectAsStateWithLifecycle()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(model::open)
    }

    Scaffold(topBar = { ScreenTopBar(title = stringResource(R.string.nav_bar_analyze)) }) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                stringResource(R.string.analyze_metadata_title),
                style = MaterialTheme.typography.titleLarge
            )
            Button(
                text = stringResource(R.string.analyze_select_ota),
                enabled = state != OtaMetadataState.Loading,
                onClick = {
                    picker.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                }
            )

            when (val current = state) {
                OtaMetadataState.Idle -> Unit
                OtaMetadataState.Loading -> LoadingIndicator()
                is OtaMetadataState.Error -> Text(
                    stringResource(current.message),
                    color = MaterialTheme.colorScheme.error
                )
                is OtaMetadataState.Loaded -> key(current) {
                    val metadata = current.metadata
                    val lines = remember(metadata) {
                        metadata.text.lineSequence()
                            .flatMap { line -> line.chunked(1024).ifEmpty { listOf("") } }
                            .toList()
                    }
                    Text(metadata.entry, style = MaterialTheme.typography.labelLarge)
                    SelectionContainer(Modifier.weight(1f)) {
                        LazyColumn(Modifier.fillMaxWidth()) {
                            items(lines) { line ->
                                Text(
                                    line,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
