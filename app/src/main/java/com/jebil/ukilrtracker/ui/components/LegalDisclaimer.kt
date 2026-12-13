package com.jebil.ukilrtracker.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties

const val UKVI_CONTINUOUS_RESIDENCE_URL =
    "https://www.gov.uk/guidance/immigration-rules/immigration-rules-appendix-continuous-residence"

@Composable
fun LegalDisclaimer(
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current

    AlertDialog(
        onDismissRequest = { /* Don't allow dismiss by clicking outside */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        ),
        icon = {
            Icon(
                imageVector = Icons.Default.Balance,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = "Independent Tool & Disclaimer",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Indefi is an independent personal travel logbook and day counter. " +
                        "It is NOT affiliated with, endorsed by, or an official tool of the UK Home Office or UKVI, and does NOT provide legal or immigration advice.\n\n" +
                        "1. Accuracy depends on your entered records and verified stamp scans.\n" +
                        "2. Calculations are based on general UKVI Appendix Continuous Residence rules, which are subject to change and exceptions.\n" +
                        "3. Always verify your absence counts against official GOV.UK guidance or consult a regulated immigration adviser (IAA/SRA).\n" +
                        "4. The developer is not responsible for immigration outcomes based on this app."
                )
                OutlinedButton(
                    onClick = { uriHandler.openUri(UKVI_CONTINUOUS_RESIDENCE_URL) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("View Official GOV.UK Guidance")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("I Understand & Accept")
            }
        }
    )
}
