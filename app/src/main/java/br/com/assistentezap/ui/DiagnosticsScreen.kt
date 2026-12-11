package br.com.assistentezap.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.assistentezap.R
import br.com.assistentezap.diagnostics.LogRing

@Composable
fun DiagnosticsScreen(ring: LogRing, onBack: () -> Unit) {
    val entries by ring.entries.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.logs_title))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onBack, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_back))
            }
            Button(onClick = { ring.clear() }, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.action_clear))
            }
        }
        LazyColumn(Modifier.weight(1f), reverseLayout = true) {
            items(entries.asReversed()) { Text(it.format()) }
        }
    }
}
