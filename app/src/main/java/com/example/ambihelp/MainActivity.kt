package com.example.ambihelp

import android.os.Bundle
import android.preference.PreferenceManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker

data class AmbulanceTier(val name: String, val equipment: String, val eta: String)

data class EmergencyRequest(
    val id: String = "", val pickup: String = "", val hospital: String = "",
    val ambulanceType: String = "", val status: String = "pending",
    val driverName: String = "", val vehicleNumber: String = "", val eta: String = ""
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Configuration.getInstance().load(applicationContext, PreferenceManager.getDefaultSharedPreferences(applicationContext))
        Configuration.getInstance().userAgentValue = "AmbiHelp-Buildathon-Pune/1.0"

        setContent { MaterialTheme { AmbiHelpApp() } }
    }
}

@Composable
fun AmbiHelpApp() {
    val db = remember { FirebaseFirestore.getInstance() }
    val red = Color(0xFFD32F2F)
    var isDriverMode by remember { mutableStateOf(false) }

    var pickup by remember { mutableStateOf("Kondhwa Budruk, Pune") }
    var hospital by remember { mutableStateOf("Ruby Hall Clinic, Pune") }
    var showTiers by remember { mutableStateOf(false) }
    var selectedTierIndex by remember { mutableIntStateOf(0) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }
    var activeRequest by remember { mutableStateOf<EmergencyRequest?>(null) }
    var pendingRequests by remember { mutableStateOf<List<EmergencyRequest>>(emptyList()) }
    var driverAcceptedRequest by remember { mutableStateOf<EmergencyRequest?>(null) }

    val pickupPoint = remember { GeoPoint(18.4771, 73.8907) }
    var ambulanceLat by remember { mutableDoubleStateOf(18.4920) }
    var ambulanceLon by remember { mutableDoubleStateOf(73.8780) }
    val mapViewState = remember { mutableStateOf<MapView?>(null) }

    val tiers = remember {
        listOf(
            AmbulanceTier("Basic Life Support", "First Aid & Stretcher • FREE", "4 mins away"),
            AmbulanceTier("Oxygen / ICU Ambulance", "Ventilator & Oxygen • FREE", "6 mins away"),
            AmbulanceTier("Cardiac Life Support", "Defibrillator & Paramedic • FREE", "8 mins away")
        )
    }

    DisposableEffect(Unit) {
        onDispose { mapViewState.value?.onPause(); mapViewState.value?.onDetach() }
    }

    DisposableEffect(activeRequestId) {
        var reg: ListenerRegistration? = null
        activeRequestId?.let { id ->
            reg = db.collection("emergencies").document(id).addSnapshotListener { s, _ ->
                if (s != null && s.exists()) {
                    activeRequest = EmergencyRequest(
                        s.id, s.getString("pickup") ?: "", s.getString("hospital") ?: "",
                        s.getString("ambulanceType") ?: "", s.getString("status") ?: "pending",
                        s.getString("driverName") ?: "", s.getString("vehicleNumber") ?: "", s.getString("eta") ?: ""
                    )
                }
            }
        }
        onDispose { reg?.remove() }
    }

    DisposableEffect(isDriverMode) {
        var reg: ListenerRegistration? = null
        if (isDriverMode) {
            reg = db.collection("emergencies").whereEqualTo("status", "pending").addSnapshotListener { snaps, _ ->
                if (snaps != null) {
                    pendingRequests = snaps.documents.map { d ->
                        EmergencyRequest(d.id, d.getString("pickup") ?: "", d.getString("hospital") ?: "", d.getString("ambulanceType") ?: "", "pending")
                    }
                }
            }
        }
        onDispose { reg?.remove() }
    }

    LaunchedEffect(activeRequest?.status) {
        if (activeRequest?.status == "accepted") {
            ambulanceLat = 18.4920; ambulanceLon = 73.8780
            repeat(20) {
                delay(1000)
                ambulanceLat += (pickupPoint.latitude - ambulanceLat) * 0.15
                ambulanceLon += (pickupPoint.longitude - ambulanceLon) * 0.15
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(
                        object : org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase(
                            "ArcGISStreetMap",
                            0, 19, 256, ".png",
                            arrayOf("https://server.arcgisonline" + ".com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/")
                        ) {
                            override fun getTileURLString(pMapTileIndex: Long): String {
                                val z = org.osmdroid.util.MapTileIndex.getZoom(pMapTileIndex)
                                val x = org.osmdroid.util.MapTileIndex.getX(pMapTileIndex)
                                val y = org.osmdroid.util.MapTileIndex.getY(pMapTileIndex)
                                return "$baseUrl$z/$y/$x"
                            }
                        }
                    )



                    setMultiTouchControls(true)
                    controller.setZoom(15.0)
                    controller.setCenter(pickupPoint)
                    onResume()
                    mapViewState.value = this
                }
            },
            update = { map ->
                map.overlays.clear()
                map.overlays.add(Marker(map).apply {
                    position = pickupPoint; setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); title = "Pickup: $pickup"
                })
                if (activeRequest?.status == "accepted" || driverAcceptedRequest != null) {
                    map.overlays.add(Marker(map).apply {
                        position = GeoPoint(ambulanceLat, ambulanceLon); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); title = "Ambulance MH 12 EMS 108"
                    })
                }
                map.invalidate()
            }
        )

        Row(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(shape = RoundedCornerShape(50), color = red, shadowElevation = 6.dp) {
                Text("🚑 AmbiHelp • FREE", color = Color.White, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
            Surface(shape = RoundedCornerShape(50), color = Color.White, shadowElevation = 6.dp, modifier = Modifier.clickable { isDriverMode = !isDriverMode }) {
                Text(if (isDriverMode) "🚑 Driver Mode" else "🧑 Patient Mode", color = Color.Black, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
            }
        }

        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp), color = Color.White, shadowElevation = 16.dp
        ) {
            Column(modifier = Modifier.navigationBarsPadding().padding(20.dp)) {
                if (isDriverMode) {
                    Text("Emergency Dispatch Console", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = red)
                    Spacer(Modifier.height(12.dp))
                    if (driverAcceptedRequest != null) {
                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("✅ Active Emergency En Route", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                Text("Pickup: ${driverAcceptedRequest!!.pickup}")
                                Text("Hospital: ${driverAcceptedRequest!!.hospital}")
                                Text("Unit: ${driverAcceptedRequest!!.ambulanceType}")
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = { db.collection("emergencies").document(driverAcceptedRequest!!.id).update("status", "completed"); driverAcceptedRequest = null },
                                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)), modifier = Modifier.fillMaxWidth()
                                ) { Text("Complete Patient Drop-off") }
                            }
                        }
                    } else if (pendingRequests.isEmpty()) {
                        Text("Standing by... Waiting for emergency SOS alerts.", color = Color.Gray, modifier = Modifier.padding(vertical = 16.dp))
                    } else {
                        val req = pendingRequests.first()
                        Card(border = BorderStroke(2.dp, red), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)), modifier = Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(16.dp)) {
                                Text("🚨 INCOMING SOS DISPATCH", fontWeight = FontWeight.Bold, color = red)
                                Text("Pickup: ${req.pickup}", fontWeight = FontWeight.SemiBold)
                                Text("Hospital: ${req.hospital}")
                                Text("Requested Unit: ${req.ambulanceType}")
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = {
                                        db.collection("emergencies").document(req.id).update(mapOf("status" to "accepted", "driverName" to "Paramedic Rahul", "vehicleNumber" to "MH 12 EMS 108", "eta" to "4 mins"))
                                        driverAcceptedRequest = req.copy(status = "accepted")
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth()
                                ) { Text("Accept Emergency Dispatch", fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                } else {
                    when (activeRequest?.status) {
                        "pending" -> {
                            val scale by rememberInfiniteTransition(label = "p").animateFloat(0.95f, 1.05f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")
                            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                                Box(Modifier.size(56.dp).scale(scale).background(red, CircleShape), contentAlignment = Alignment.Center) { Text("🚨", fontSize = 26.sp) }
                                Spacer(Modifier.height(12.dp))
                                Text("Locating nearest free ambulance...", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = red)
                                Text("Broadcasting SOS to nearby emergency units", color = Color.Gray, fontSize = 13.sp)
                                Spacer(Modifier.height(12.dp))
                                OutlinedButton(onClick = { activeRequestId?.let { db.collection("emergencies").document(it).delete() }; activeRequestId = null; activeRequest = null }) {
                                    Text("Cancel Request", color = red)
                                }
                            }
                        }
                        "accepted" -> {
                            Text("✅ Ambulance Dispatched! (FREE)", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                            Spacer(Modifier.height(8.dp))
                            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F5F5)), modifier = Modifier.fillMaxWidth()) {
                                Column(Modifier.padding(14.dp)) {
                                    Text("Driver: ${activeRequest?.driverName}", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Text("Ambulance No: ${activeRequest?.vehicleNumber}", fontWeight = FontWeight.SemiBold)
                                    Text("Unit Type: ${activeRequest?.ambulanceType}")
                                    Text("Estimated Arrival: ${activeRequest?.eta}", color = red, fontWeight = FontWeight.Bold)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            Button(onClick = { activeRequestId = null; activeRequest = null; showTiers = false }, colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray), modifier = Modifier.fillMaxWidth()) {
                                Text("Done / New Emergency")
                            }
                        }
                        else -> {
                            Text("Free Emergency Ambulance Dispatch", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(value = pickup, onValueChange = { pickup = it }, label = { Text("Patient Pickup Location") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(value = hospital, onValueChange = { hospital = it }, label = { Text("Destination Hospital") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(12.dp))
                            if (!showTiers) {
                                Button(onClick = { if (pickup.isNotBlank() && hospital.isNotBlank()) showTiers = true }, colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth().height(50.dp)) {
                                    Text("Find Free Ambulances", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                }
                            } else {
                                tiers.forEachIndexed { idx, tier ->
                                    val sel = selectedTierIndex == idx
                                    Card(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp).clickable { selectedTierIndex = idx },
                                        border = BorderStroke(if (sel) 2.dp else 1.dp, if (sel) red else Color.LightGray),
                                        colors = CardDefaults.cardColors(containerColor = if (sel) Color(0xFFFFEBEE) else Color.White)
                                    ) {
                                        Row(Modifier.padding(12.dp).fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                            Column { Text("🚑 ${tier.name}", fontWeight = FontWeight.Bold); Text(tier.equipment, fontSize = 12.sp, color = Color.DarkGray) }
                                            Text(tier.eta, fontWeight = FontWeight.Bold, color = red)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(10.dp))
                                Button(
                                    onClick = {
                                        val chosen = tiers[selectedTierIndex]
                                        db.collection("emergencies").add(hashMapOf("pickup" to pickup, "hospital" to hospital, "ambulanceType" to chosen.name, "status" to "pending", "driverName" to "", "vehicleNumber" to "", "eta" to ""))
                                            .addOnSuccessListener { activeRequestId = it.id }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth().height(52.dp)
                                ) { Text("Dispatch Free Emergency Ambulance", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        }
    }
}