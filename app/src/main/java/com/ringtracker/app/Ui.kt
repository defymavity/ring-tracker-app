package com.ringtracker.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun RingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = lightColorScheme(
            primary = Color(0xFF3F6B5E),
            onPrimary = Color.White,
            secondary = Color(0xFF6B5E3F),
            background = Color(0xFFF6F4EF),
            surface = Color(0xFFFFFFFF),
            error = Color(0xFFB3261E)
        ),
        content = content
    )
}

/** The full-screen, alarm-clock style screen. */
@Composable
fun AlarmScreen(
    title: String,
    detail: String,
    choices: List<Cycle.Choice>,
    isTest: Boolean,
    onChoice: (Cycle.Choice?) -> Unit,
    onSnooze15: () -> Unit,
    onSnooze60: () -> Unit,
    onSnooze180: () -> Unit,
    onTomorrow: () -> Unit,
    onPickTime: () -> Unit
) {
    val bg = Color(0xFF14231F)
    val outlineColors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)

    Surface(modifier = Modifier.fillMaxSize(), color = bg) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = if (isTest) "TEST ALARM" else "RING ALARM",
                color = Color(0xFF9FC9BC),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(20.dp))
            Text(
                text = title,
                color = Color.White,
                fontSize = 34.sp,
                lineHeight = 40.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = detail,
                color = Color(0xFFDDE9E5),
                fontSize = 20.sp,
                modifier = Modifier.fillMaxWidth(),
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(40.dp))

            if (isTest) {
                Button(
                    onClick = { onChoice(null) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(76.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF14231F)
                    )
                ) {
                    Text("Stop test", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            } else {
                choices.forEachIndexed { index, choice ->
                    if (index > 0) Spacer(Modifier.height(12.dp))
                    if (index == 0) {
                        Button(
                            onClick = { onChoice(choice) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = Color(0xFF14231F)
                            )
                        ) {
                            Text(choice.label, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    } else {
                        OutlinedButton(
                            onClick = { onChoice(choice) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(76.dp),
                            colors = outlineColors
                        ) {
                            Text(choice.label, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            if (!isTest) {
                Spacer(Modifier.height(28.dp))
                Text(
                    text = "Not yet? Push it back",
                    color = Color(0xFF9FC9BC),
                    fontSize = 16.sp,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onSnooze15,
                        modifier = Modifier.weight(1f),
                        colors = outlineColors
                    ) { Text("15 min") }
                    OutlinedButton(
                        onClick = onSnooze60,
                        modifier = Modifier.weight(1f),
                        colors = outlineColors
                    ) { Text("1 hour") }
                    OutlinedButton(
                        onClick = onSnooze180,
                        modifier = Modifier.weight(1f),
                        colors = outlineColors
                    ) { Text("3 hours") }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onTomorrow,
                        modifier = Modifier.weight(1f),
                        colors = outlineColors
                    ) { Text("Tomorrow") }
                    OutlinedButton(
                        onClick = onPickTime,
                        modifier = Modifier.weight(1f),
                        colors = outlineColors
                    ) { Text("Pick a time") }
                }
            }
        }
    }
}
