package com.example.ambihelp.ui.home

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Air
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MedicalServices
import androidx.compose.material.icons.filled.MonitorHeart
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ambihelp.R
import com.example.ambihelp.ui.map.OsmMap
import com.example.ambihelp.ui.theme.AmbihelpTheme
import com.example.ambihelp.ui.theme.EmergencyRed
import com.example.ambihelp.ui.theme.FieldBorder
import com.example.ambihelp.ui.theme.Ink
import com.example.ambihelp.ui.theme.Muted

private val SelectedFill = Color(0xFFFFEBEE)
private val TagFill = Color(0xFFF3F4F6)

private data class AmbulanceOption(
    val id: String,
    val title: String,
    val equipment: String,
    val arrival: String,
    val icon: ImageVector,
)

@Composable
fun HomeScreen(modifier: Modifier = Modifier) {
    var bottomOverlayPx by remember { mutableIntStateOf(0) }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        OsmMap(
            bottomOverlayPx = bottomOverlayPx,
            modifier = Modifier.fillMaxSize(),
        )
        BookingCard(
            maxHeight = maxHeight * 0.78f,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { bottomOverlayPx = it.height }
                .navigationBarsPadding()
                .imePadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
        )
    }
}

@Composable
private fun BookingCard(
    maxHeight: Dp,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var pickup by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf("") }
    var showOptions by remember { mutableStateOf(false) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    val options = ambulanceOptions()
    val missingLocationsMessage = stringResource(R.string.enter_both_locations)
    val selectAmbulanceMessage = stringResource(R.string.select_ambulance)

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 12.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .background(EmergencyRed),
            )
            Column(
                modifier = Modifier
                    .heightIn(max = maxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stringResource(R.string.booking_title),
                        color = EmergencyRed,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Text(
                        text = stringResource(R.string.booking_subtitle),
                        color = Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                LocationField(
                    value = pickup,
                    onValueChange = {
                        pickup = it
                        showOptions = false
                        selectedId = null
                    },
                    label = stringResource(R.string.patient_pickup_location),
                    icon = Icons.Filled.Place,
                )
                LocationField(
                    value = destination,
                    onValueChange = {
                        destination = it
                        showOptions = false
                        selectedId = null
                    },
                    label = stringResource(R.string.destination_hospital),
                    icon = Icons.Filled.LocationOn,
                )
                EmergencyButton(
                    text = stringResource(R.string.find_ambulances),
                    onClick = {
                        if (pickup.isBlank() || destination.isBlank()) {
                            Toast.makeText(context, missingLocationsMessage, Toast.LENGTH_SHORT).show()
                        } else {
                            selectedId = null
                            showOptions = true
                        }
                    },
                )
                AnimatedVisibility(
                    visible = showOptions,
                    enter = fadeIn() + expandVertically(),
                    exit = fadeOut() + shrinkVertically(),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            text = stringResource(R.string.nearby_ambulances),
                            color = Ink,
                            fontWeight = FontWeight.SemiBold,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        options.forEach { option ->
                            AmbulanceOptionRow(
                                option = option,
                                selected = option.id == selectedId,
                                onClick = { selectedId = option.id },
                            )
                        }
                        EmergencyButton(
                            text = stringResource(R.string.dispatch_ambulance),
                            bold = true,
                            onClick = {
                                val selected = options.find { it.id == selectedId }
                                if (selected == null) {
                                    Toast.makeText(context, selectAmbulanceMessage, Toast.LENGTH_SHORT).show()
                                } else {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.ambulance_dispatched, selected.title),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ambulanceOptions(): List<AmbulanceOption> {
    return listOf(
        AmbulanceOption(
            id = "bls",
            title = stringResource(R.string.bls_title),
            equipment = stringResource(R.string.bls_equipment),
            arrival = stringResource(R.string.bls_arrival),
            icon = Icons.Filled.MedicalServices,
        ),
        AmbulanceOption(
            id = "icu",
            title = stringResource(R.string.icu_title),
            equipment = stringResource(R.string.icu_equipment),
            arrival = stringResource(R.string.icu_arrival),
            icon = Icons.Filled.Air,
        ),
        AmbulanceOption(
            id = "cardiac",
            title = stringResource(R.string.cardiac_title),
            equipment = stringResource(R.string.cardiac_equipment),
            arrival = stringResource(R.string.cardiac_arrival),
            icon = Icons.Filled.MonitorHeart,
        ),
    )
}

@Composable
private fun AmbulanceOptionRow(
    option: AmbulanceOption,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) EmergencyRed else FieldBorder,
                shape = shape,
            )
            .background(if (selected) SelectedFill else Color.White)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (selected) EmergencyRed else SelectedFill),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = option.icon,
                contentDescription = null,
                tint = if (selected) Color.White else EmergencyRed,
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = option.title,
                color = if (selected) EmergencyRed else Ink,
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = option.equipment,
                color = if (selected) EmergencyRed else Ink,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (selected) Color.White else TagFill)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
        }
        Text(
            text = option.arrival,
            color = EmergencyRed,
            fontWeight = FontWeight.Bold,
            fontSize = 13.sp,
        )
    }
}

@Composable
private fun EmergencyButton(
    text: String,
    onClick: () -> Unit,
    bold: Boolean = false,
) {
    Button(
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .height(52.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = EmergencyRed,
            contentColor = Color.White,
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp),
    ) {
        Text(
            text = text,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = 16.sp,
        )
    }
}

@Composable
private fun LocationField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    icon: ImageVector,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
            )
        },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = Ink,
            unfocusedTextColor = Ink,
            focusedContainerColor = Color.White,
            unfocusedContainerColor = Color.White,
            cursorColor = EmergencyRed,
            focusedBorderColor = EmergencyRed,
            unfocusedBorderColor = FieldBorder,
            focusedLabelColor = EmergencyRed,
            unfocusedLabelColor = Muted,
            focusedLeadingIconColor = EmergencyRed,
            unfocusedLeadingIconColor = Muted,
        ),
    )
}

@Preview(showBackground = true)
@Composable
private fun HomeScreenPreview() {
    AmbihelpTheme {
        HomeScreen()
    }
}
