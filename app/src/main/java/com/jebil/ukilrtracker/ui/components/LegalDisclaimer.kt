package com.jebil.ukilrtracker.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Balance
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.DialogProperties

@Composable
fun LegalDisclaimer(
    onDismiss: () -> Unit
) {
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
                text = "Legal Disclaimer",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Text(
                text = "This application is designed to help you track your absences from the UK for immigration purposes. " +
                        "However, it is NOT an official tool and does NOT provide legal advice.\n\n" +
                        "1. Data accuracy depends on your input.\n" +
                        "2. Calculations are based on general UK Home Office rules which are subject to change.\n" +
                        "3. Always consult with a qualified legal professional or the Home Office for official guidance.\n" +
                        "4. The developer is not responsible for any immigration issues resulting from the use of this app.",
                textAlign = TextAlign.Justify
            )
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
