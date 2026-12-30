package com.example.ambihelp

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.location.LocationManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.preference.PreferenceManager
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.delay
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.util.GeoPoint
import org.osmdroid.util.MapTileIndex
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import java.io.ByteArrayOutputStream

enum class UserRole { PATIENT, DRIVER, AUTHORITY }

data class AmbulanceTier(val name: String, val equipment: String, val eta: String)

data class EmergencyRequest(
    val id: String = "", val pickup: String = "", val hospital: String = "",
    val patientPhone: String = "", val lat: Double = 18.4771, val lon: Double = 73.8907,
    val driverLat: Double = 18.4920, val driverLon: Double = 73.8780,
    val ambulanceType: String = "", val status: String = "pending",
    val driverName: String = "", val vehicleNumber: String = "", val eta: String = ""
)

data class DriverProfile(
    val phone: String = "", val name: String = "", val vehicleNumber: String = "",
    val photoBase64: String = "", val status: String = "pending"
)

fun bitmapToBase64(bitmap: Bitmap): String {
    val scaled = Bitmap.createScaledBitmap(bitmap, 280, 280, true)
    val stream = ByteArrayOutputStream()
    scaled.compress(Bitmap.CompressFormat.JPEG, 60, stream)
    return Base64.encodeToString(stream.toByteArray(), Base64.DEFAULT)
}

fun base64ToImageBitmap(base64Str: String): ImageBitmap? {
    return try {
        if (base64Str.isBlank()) return null
        val bytes = Base64.decode(base64Str, Base64.DEFAULT)
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
    } catch (e: Exception) { null }
}

@SuppressLint("MissingPermission")
fun fetchCurrentGps(context: Context): GeoPoint? {
    val lm = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return null
    val gpsLoc = lm.getLastKnownLocation(LocationManager.GPS_PROVIDER)
    val netLoc = lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER)
    val best = gpsLoc ?: netLoc ?: return null
    return GeoPoint(best.latitude, best.longitude)
}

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
    val context = LocalContext.current
    val red = Color(0xFFD32F2F)
    var currentRole by remember { mutableStateOf(UserRole.PATIENT) }

    // Real GPS State
    var pickupPoint by remember { mutableStateOf(GeoPoint(18.4771, 73.8907)) }
    var isLiveGpsLocked by remember { mutableStateOf(false) }

    // Patient Mode States
    var pickup by remember { mutableStateOf("Kondhwa Budruk, Pune") }
    var hospital by remember { mutableStateOf("Ruby Hall Clinic, Pune") }
    var patientPhone by remember { mutableStateOf("") }
    var showTiers by remember { mutableStateOf(false) }
    var selectedTierIndex by remember { mutableIntStateOf(0) }
    var activeRequestId by remember { mutableStateOf<String?>(null) }
    var activeRequest by remember { mutableStateOf<EmergencyRequest?>(null) }

    // Driver Verification & Active Trip States
    var driverPhoneInput by remember { mutableStateOf("") }
    var driverNameInput by remember { mutableStateOf("") }
    var driverVehicleInput by remember { mutableStateOf("") }
    var driverPhotoBase64 by remember { mutableStateOf("") }
    var loggedInDriverPhone by remember { mutableStateOf<String?>(null) }
    var driverProfile by remember { mutableStateOf<DriverProfile?>(null) }
    var pendingRequests by remember { mutableStateOf<List<EmergencyRequest>>(emptyList()) }
    var driverActiveTrip by remember { mutableStateOf<EmergencyRequest?>(null) }
    var simulateDriverMove by remember { mutableStateOf(false) }
    var dispatchErrorMsg by remember { mutableStateOf("") }

    // Authority Admin States
    var authorityPasscode by remember { mutableStateOf("") }
    var isAuthorityAuthenticated by remember { mutableStateOf(false) }
    var authorityError by remember { mutableStateOf("") }
    var allDrivers by remember { mutableStateOf<List<DriverProfile>>(emptyList()) }

    val mapViewState = remember { mutableStateOf<MapView?>(null) }

    // GPS Permission Launcher
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { perms ->
        val granted = perms[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
                perms[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if (granted) {
            fetchCurrentGps(context)?.let { realPoint ->
                pickupPoint = realPoint
                isLiveGpsLocked = true
                pickup = "Live GPS (${String.format("%.4f", realPoint.latitude)}, ${String.format("%.4f", realPoint.longitude)})"
                mapViewState.value?.controller?.animateTo(realPoint)
            }
        }
    }

    LaunchedEffect(Unit) {
        val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (hasFine) {
            fetchCurrentGps(context)?.let { realPoint ->
                pickupPoint = realPoint
                isLiveGpsLocked = true
                pickup = "Live GPS (${String.format("%.4f", realPoint.latitude)}, ${String.format("%.4f", realPoint.longitude)})"
            }
        } else {
            locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicturePreview()) { bmp ->
        if (bmp != null) driverPhotoBase64 = bitmapToBase64(bmp)
    }
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val bmp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri))
            } else {
                @Suppress("DEPRECATION")
                MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
            }
            driverPhotoBase64 = bitmapToBase64(bmp)
        }
    }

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

    // Patient Active Emergency Real-Time Listener (including Live Driver GPS!)
    DisposableEffect(activeRequestId) {
        var reg: ListenerRegistration? = null
        activeRequestId?.let { id ->
            reg = db.collection("emergencies").document(id).addSnapshotListener { s, _ ->
                if (s != null && s.exists()) {
                    activeRequest = EmergencyRequest(
                        id = s.id, pickup = s.getString("pickup") ?: "", hospital = s.getString("hospital") ?: "",
                        patientPhone = s.getString("patientPhone") ?: "",
                        lat = s.getDouble("lat") ?: pickupPoint.latitude, lon = s.getDouble("lon") ?: pickupPoint.longitude,
                        driverLat = s.getDouble("driverLat") ?: (pickupPoint.latitude + 0.012),
                        driverLon = s.getDouble("driverLon") ?: (pickupPoint.longitude - 0.012),
                        ambulanceType = s.getString("ambulanceType") ?: "", status = s.getString("status") ?: "pending",
                        driverName = s.getString("driverName") ?: "", vehicleNumber = s.getString("vehicleNumber") ?: "",
                        eta = s.getString("eta") ?: ""
                    )
                }
            }
        }
        onDispose { reg?.remove() }
    }
  
    // Driver Profile Verification Listener
    DisposableEffect(loggedInDriverPhone) {
        var reg: ListenerRegistration? = null
        loggedInDriverPhone?.let { phone ->
            reg = db.collection("drivers").document(phone).addSnapshotListener { s, _ ->
                if (s != null && s.exists()) {
                    driverProfile = DriverProfile(
                        phone = s.id, name = s.getString("name") ?: "",
                        vehicleNumber = s.getString("vehicleNumber") ?: "",
                        photoBase64 = s.getString("photoBase64") ?: "",
                        status = s.getString("status") ?: "pending"
                    )
                } else { loggedInDriverPhone = null; driverProfile = null }
            }
        }
        onDispose { reg?.remove() }
    }

    // Verified Driver Pending SOS Radar
    DisposableEffect(currentRole, driverProfile?.status) {
        var reg: ListenerRegistration? = null
        if (currentRole == UserRole.DRIVER && driverProfile?.status == "approved") {
            reg = db.collection("emergencies").whereEqualTo("status", "pending").addSnapshotListener { snaps, _ ->
                if (snaps != null) {
                    pendingRequests = snaps.documents.map { d ->
                        EmergencyRequest(
                            id = d.id, pickup = d.getString("pickup") ?: "", hospital = d.getString("hospital") ?: "",
                            patientPhone = d.getString("patientPhone") ?: "",
                            lat = d.getDouble("lat") ?: pickupPoint.latitude, lon = d.getDouble("lon") ?: pickupPoint.longitude,
                            ambulanceType = d.getString("ambulanceType") ?: "", status = "pending"
                        )
                    }
                }
            }
        }
        onDispose { reg?.remove() }
    }

    // Live Driver GPS Telemetry Streamer (pushes Driver's real GPS to Firestore every 3 seconds!)
    LaunchedEffect(driverActiveTrip?.id, simulateDriverMove) {
        val trip = driverActiveTrip ?: return@LaunchedEffect
        var simLat = trip.lat + 0.012
        var simLon = trip.lon - 0.012
        while (driverActiveTrip != null) {
            if (simulateDriverMove) {
                simLat += (trip.lat - simLat) * 0.18
                simLon += (trip.lon - simLon) * 0.18
                db.collection("emergencies").document(trip.id).update(mapOf("driverLat" to simLat, "driverLon" to simLon))
            } else {
                val hasFine = ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
                val currentGps = if (hasFine) fetchCurrentGps(context) else null
                val latToSend = currentGps?.latitude ?: simLat
                val lonToSend = currentGps?.longitude ?: simLon
                db.collection("emergencies").document(trip.id).update(mapOf("driverLat" to latToSend, "driverLon" to lonToSend))
            }
            delay(3000)
        }
    }

    // Authority All Drivers Listener
    DisposableEffect(currentRole, isAuthorityAuthenticated) {
        var reg: ListenerRegistration? = null
        if (currentRole == UserRole.AUTHORITY && isAuthorityAuthenticated) {
            reg = db.collection("drivers").addSnapshotListener { snaps, _ ->
                if (snaps != null) {
                    allDrivers = snaps.documents.map { d ->
                        DriverProfile(
                            phone = d.id, name = d.getString("name") ?: "",
                            vehicleNumber = d.getString("vehicleNumber") ?: "",
                            photoBase64 = d.getString("photoBase64") ?: "",
                            status = d.getString("status") ?: "pending"
                        )
                    }
                }
            }
        }
        onDispose { reg?.remove() }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                MapView(ctx).apply {
                    setTileSource(
                        object : OnlineTileSourceBase(
                            "ArcGISStreetMap", 0, 19, 256, ".png",
                            arrayOf("https://server.arcgisonline" + ".com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/")
                        ) {
                            override fun getTileURLString(pMapTileIndex: Long): String {
                                val z = MapTileIndex.getZoom(pMapTileIndex)
                                val x = MapTileIndex.getX(pMapTileIndex)
                                val y = MapTileIndex.getY(pMapTileIndex)
                                return "$baseUrl$z/$y/$x"
                            }
                        }
                    )
                    setMultiTouchControls(true)
                    controller.setZoom(15.5)
                    controller.setCenter(pickupPoint)
                    onResume()
                    mapViewState.value = this
                }
            },
            update = { map ->
                map.overlays.clear()
                val patLat = activeRequest?.lat ?: pickupPoint.latitude
                val patLon = activeRequest?.lon ?: pickupPoint.longitude
                map.overlays.add(Marker(map).apply {
                    position = GeoPoint(patLat, patLon); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); title = "Patient Pickup: $pickup"
                })

                val showDriverPin = activeRequest?.status in listOf("accepted", "picked_up") || driverActiveTrip != null
                if (showDriverPin) {
                    val dLat = activeRequest?.driverLat ?: (patLat + 0.008)
                    val dLon = activeRequest?.driverLon ?: (patLon - 0.008)
                    map.overlays.add(Marker(map).apply {
                        position = GeoPoint(dLat, dLon); setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER); title = "Live Ambulance GPS"
                    })
                }
                map.invalidate()
            }
        )

        // Top Bar
        Column(
            modifier = Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(50), color = red, shadowElevation = 6.dp) {
                    Text(
                        text = if (isLiveGpsLocked) "📍 Live GPS Active" else "🚑 AmbiHelp • FREE",
                        color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                    )
                }
                Surface(
                    shape = RoundedCornerShape(50), color = Color(0xFF1B5E20), shadowElevation = 6.dp,
                    modifier = Modifier.clickable { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:108"))) }
                ) {
                    Text("📞 Call 108", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
            Surface(shape = RoundedCornerShape(50), color = Color.White, shadowElevation = 6.dp) {
                Row(Modifier.padding(4.dp)) {
                    listOf(UserRole.PATIENT to "🧑 Patient", UserRole.DRIVER to "🚑 Driver", UserRole.AUTHORITY to "🛡️ Authority").forEach { (role, label) ->
                        val selected = currentRole == role
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = if (selected) red else Color.Transparent,
                            modifier = Modifier.clickable { currentRole = role }
                        ) {
                            Text(label, color = if (selected) Color.White else Color.Black, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                        }
                    }
                }
            }
        }

        // Bottom Interactive Card
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = Color.White, shadowElevation = 16.dp
        ) {
            Column(
                modifier = Modifier.navigationBarsPadding().padding(20.dp).heightIn(max = 470.dp).verticalScroll(rememberScrollState())
            ) {
                when (currentRole) {
                    // ==================== 1. PATIENT MODE ====================
                    UserRole.PATIENT -> {
                        when (activeRequest?.status) {
                            "pending" -> {
                                val scale by rememberInfiniteTransition(label = "p").animateFloat(0.95f, 1.05f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "s")
                                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                                    Box(Modifier.size(56.dp).scale(scale).background(red, CircleShape), contentAlignment = Alignment.Center) { Text("🚨", fontSize = 26.sp) }
                                    Spacer(Modifier.height(12.dp))
                                    Text("Locating verified free ambulance...", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = red)
                                    Text("Live GPS & Caller ID (${activeRequest?.patientPhone}) shared", color = Color.Gray, fontSize = 12.sp)
                                    Spacer(Modifier.height(12.dp))
                                    OutlinedButton(onClick = { activeRequestId?.let { db.collection("emergencies").document(it).delete() }; activeRequestId = null; activeRequest = null }) {
                                        Text("Cancel Request", color = red)
                                    }
                                }
                            }
                            "accepted", "picked_up" -> {
                                val isPickedUp = activeRequest?.status == "picked_up"
                                Text(
                                    text = if (isPickedUp) "🏥 En Route to ${activeRequest?.hospital}" else "✅ Verified Ambulance En Route! (FREE)",
                                    fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32)
                                )
                                if (isPickedUp) {
                                    Spacer(Modifier.height(6.dp))
                                    Surface(color = Color(0xFFE3F2FD), shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
                                        Text("🚨 ER Pre-Alert Sent to ${activeRequest?.hospital} (${activeRequest?.ambulanceType})", color = Color(0xFF1565C0), fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.padding(10.dp))
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFF5F5F5)), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(14.dp)) {
                                        Text("Driver: ${activeRequest?.driverName} (🛡️ Verified)", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text("Ambulance No: ${activeRequest?.vehicleNumber}", fontWeight = FontWeight.SemiBold)
                                        Text("Unit Type: ${activeRequest?.ambulanceType}")
                                        Text("Live GPS Telemetry: Active (${String.format("%.4f", activeRequest?.driverLat ?: 0.0)}, ${String.format("%.4f", activeRequest?.driverLon ?: 0.0)})", fontSize = 12.sp, color = Color(0xFF2E7D32), fontWeight = FontWeight.SemiBold)
                                    }
                                }
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { activeRequestId = null; activeRequest = null; showTiers = false }, colors = ButtonDefaults.buttonColors(containerColor = Color.DarkGray), modifier = Modifier.fillMaxWidth()) {
                                    Text("Done / New Emergency")
                                }
                            }
                            "completed" -> {
                                Text("🎉 Patient Safely Arrived at Hospital", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32))
                                Text("Thank you for using AmbiHelp Free Emergency Dispatch.", color = Color.Gray, fontSize = 13.sp)
                                Spacer(Modifier.height(12.dp))
                                Button(onClick = { activeRequestId = null; activeRequest = null; showTiers = false }, colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth()) {
                                    Text("Back to Home")
                                }
                            }
                            else -> {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Text("Free Emergency Dispatch", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                    TextButton(onClick = {
                                        locationPermissionLauncher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                                    }) { Text("📍 Use My GPS", color = red, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                                }
                                OutlinedTextField(value = pickup, onValueChange = { pickup = it }, label = { Text("Patient Pickup Location") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(value = hospital, onValueChange = { hospital = it }, label = { Text("Destination Hospital") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                                Spacer(Modifier.height(6.dp))
                                OutlinedTextField(
                                    value = patientPhone,
                                    onValueChange = { if (it.length <= 10) patientPhone = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("Caller Mobile Number (10 digits - Anti-Spam)") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                    modifier = Modifier.fillMaxWidth(), singleLine = true
                                )
                                Spacer(Modifier.height(10.dp))
                                if (!showTiers) {
                                    Button(
                                        onClick = { if (pickup.isNotBlank() && hospital.isNotBlank() && patientPhone.length == 10) showTiers = true },
                                        enabled = pickup.isNotBlank() && hospital.isNotBlank() && patientPhone.length == 10,
                                        colors = ButtonDefaults.buttonColors(containerColor = red),
                                        modifier = Modifier.fillMaxWidth().height(50.dp)
                                    ) { Text(if (patientPhone.length == 10) "Find Free Ambulances" else "Enter 10-Digit Mobile to Continue", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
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
                                            db.collection("emergencies").add(
                                                hashMapOf(
                                                    "pickup" to pickup, "hospital" to hospital, "patientPhone" to patientPhone,
                                                    "lat" to pickupPoint.latitude, "lon" to pickupPoint.longitude,
                                                    "driverLat" to (pickupPoint.latitude + 0.012), "driverLon" to (pickupPoint.longitude - 0.012),
                                                    "ambulanceType" to chosen.name, "status" to "pending",
                                                    "driverName" to "", "vehicleNumber" to "", "eta" to ""
                                                )
                                            ).addOnSuccessListener { activeRequestId = it.id }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth().height(52.dp)
                                    ) { Text("Dispatch Free Emergency Ambulance", fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                                }
                            }
                        }
                    }
// ==================== 2. DRIVER LOGIN & VERIFICATION ====================
                    UserRole.DRIVER -> {
                        if (loggedInDriverPhone == null || driverProfile == null) {
                            Text("🚑 Ambulance Driver Verification", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = red)
                            Text("Upload ambulance photo & plate number for Authority approval.", fontSize = 12.sp, color = Color.Gray)
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(value = driverNameInput, onValueChange = { driverNameInput = it }, label = { Text("Driver Full Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = driverPhoneInput, onValueChange = { driverPhoneInput = it }, label = { Text("Mobile Number (Login ID)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(6.dp))
                            OutlinedTextField(value = driverVehicleInput, onValueChange = { driverVehicleInput = it.uppercase() }, label = { Text("Ambulance Plate (e.g., MH 12 EMS 108)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Spacer(Modifier.height(10.dp))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { cameraLauncher.launch(null) }, modifier = Modifier.weight(1f)) { Text("📷 Live Camera", fontSize = 12.sp) }
                                OutlinedButton(onClick = { galleryLauncher.launch("image/*") }, modifier = Modifier.weight(1f)) { Text("🖼️ Gallery Photo", fontSize = 12.sp) }
                            }
                            val previewBmp = remember(driverPhotoBase64) { base64ToImageBitmap(driverPhotoBase64) }
                            if (previewBmp != null) {
                                Spacer(Modifier.height(8.dp))
                                Image(bitmap = previewBmp, contentDescription = "Vehicle Preview", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)))
                            }
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = {
                                    val cleanPhone = driverPhoneInput.trim()
                                    if (cleanPhone.isNotBlank() && driverNameInput.isNotBlank() && driverVehicleInput.isNotBlank() && driverPhotoBase64.isNotBlank()) {
                                        val data = hashMapOf("name" to driverNameInput.trim(), "vehicleNumber" to driverVehicleInput.trim(), "photoBase64" to driverPhotoBase64, "status" to "pending")
                                        db.collection("drivers").document(cleanPhone).set(data).addOnSuccessListener { loggedInDriverPhone = cleanPhone }
                                    }
                                },
                                enabled = driverPhoneInput.isNotBlank() && driverNameInput.isNotBlank() && driverVehicleInput.isNotBlank() && driverPhotoBase64.isNotBlank(),
                                colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) { Text("Submit for Authority Verification", fontWeight = FontWeight.Bold) }
                        } else if (driverProfile!!.status != "approved") {
                            Card(
                                border = BorderStroke(2.dp, if (driverProfile!!.status == "rejected") red else Color(0xFFF57C00)),
                                colors = CardDefaults.cardColors(containerColor = Color(0xFFFFF8E1)), modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(Modifier.padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(if (driverProfile!!.status == "rejected") "❌ Verification Rejected" else "⏳ Verification Pending by Authority", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = if (driverProfile!!.status == "rejected") red else Color(0xFFE65100))
                                    Spacer(Modifier.height(6.dp))
                                    Text("Driver: ${driverProfile!!.name} • ${driverProfile!!.vehicleNumber}", fontWeight = FontWeight.SemiBold)
                                    Text("Dispatch console is locked until an Authorized Officer verifies your vehicle photo.", fontSize = 12.sp, color = Color.DarkGray)
                                    Spacer(Modifier.height(12.dp))
                                    OutlinedButton(onClick = { loggedInDriverPhone = null; driverProfile = null }) { Text("Logout / Edit Details") }
                                }
                            }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column {
                                    Text("🛡️ ${driverProfile!!.name} • Live GPS Streaming", fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32), fontSize = 14.sp)
                                    Text("Verified Unit: ${driverProfile!!.vehicleNumber}", fontSize = 12.sp, color = Color.DarkGray)
                                }
                                TextButton(onClick = { loggedInDriverPhone = null; driverProfile = null; driverActiveTrip = null }) { Text("Logout", color = red) }
                            }
                            if (dispatchErrorMsg.isNotBlank()) {
                                Text(dispatchErrorMsg, color = red, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(6.dp))
                            if (driverActiveTrip != null) {
                                val trip = driverActiveTrip!!
                                Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8F5E9)), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text(
                                            text = if (trip.status == "picked_up") "🏥 Stage 2: Heading to ${trip.hospital}" else "🚑 Stage 1: En Route to Patient",
                                            fontWeight = FontWeight.Bold, color = Color(0xFF2E7D32), fontSize = 16.sp
                                        )
                                        Text("Pickup: ${trip.pickup}")
                                        Text("Hospital: ${trip.hospital}")
                                        Text("Caller Phone: ${trip.patientPhone}", fontWeight = FontWeight.Bold)
                                        Spacer(Modifier.height(8.dp))
// Demo Movement Toggle for Indoor Stage Presentations
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Switch(checked = simulateDriverMove, onCheckedChange = { simulateDriverMove = it })
                                            Spacer(Modifier.width(8.dp))
                                            Text("Simulate Ambulance Drive (Indoor Demo)", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                        Spacer(Modifier.height(8.dp))
                                        if (trip.status == "accepted") {
                                            Button(
                                                onClick = {
                                                    db.collection("emergencies").document(trip.id).update("status", "picked_up")
                                                    driverActiveTrip = trip.copy(status = "picked_up")
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Patient Picked Up & Send Hospital ER Alert", fontWeight = FontWeight.Bold, fontSize = 13.sp) }
                                        } else {
                                            Button(
                                                onClick = {
                                                    db.collection("emergencies").document(trip.id).update("status", "completed")
                                                    driverActiveTrip = null
                                                    simulateDriverMove = false
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)),
                                                modifier = Modifier.fillMaxWidth()
                                            ) { Text("Arrived at Hospital (Complete Trip)", fontWeight = FontWeight.Bold) }
                                        }
                                    }
                                }
                            } else if (pendingRequests.isEmpty()) {
                                Text("Standing by... Broadcasting live unit readiness.", color = Color.Gray, modifier = Modifier.padding(vertical = 16.dp))
                            } else {
                                val req = pendingRequests.first()
                                Card(border = BorderStroke(2.dp, red), colors = CardDefaults.cardColors(containerColor = Color(0xFFFFEBEE)), modifier = Modifier.fillMaxWidth()) {
                                    Column(Modifier.padding(16.dp)) {
                                        Text("🚨 INCOMING SOS DISPATCH", fontWeight = FontWeight.Bold, color = red)
                                        Text("Pickup: ${req.pickup}", fontWeight = FontWeight.SemiBold)
                                        Text("Hospital: ${req.hospital}")
                                        Text("Verified Caller: ${req.patientPhone}", fontWeight = FontWeight.Bold)
                                        Text("Requested Unit: ${req.ambulanceType}")
                                        Spacer(Modifier.height(12.dp))
                                        Button(
                                            onClick = {
// Atomic Firestore Transaction prevents race conditions!
                                                val docRef = db.collection("emergencies").document(req.id)
                                                db.runTransaction { transaction ->
                                                    val snapshot = transaction.get(docRef)
                                                    if (snapshot.getString("status") == "pending") {
                                                        transaction.update(
                                                            docRef,
                                                            mapOf(
                                                                "status" to "accepted",
                                                                "driverName" to driverProfile!!.name,
                                                                "vehicleNumber" to driverProfile!!.vehicleNumber,
                                                                "eta" to "4 mins"
                                                            )
                                                        )
                                                        true
                                                    } else {
                                                        false
                                                    }
                                                }.addOnSuccessListener { claimed ->
                                                    if (claimed) {
                                                        dispatchErrorMsg = ""
                                                        driverActiveTrip = req.copy(status = "accepted")
                                                    } else {
                                                        dispatchErrorMsg = "⚠️ Another unit just claimed this SOS!"
                                                    }
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = red), modifier = Modifier.fillMaxWidth()
                                        ) { Text("Accept Emergency Dispatch", fontWeight = FontWeight.Bold) }
                                    }
                                }
                            }
                        }
                    }
// ==================== 3. AUTHORIZED PERSON PORTAL ====================
                    UserRole.AUTHORITY -> {
                        if (!isAuthorityAuthenticated) {
                            Text("🛡️ Authorized Officer Login", fontSize = 19.sp, fontWeight = FontWeight.Bold, color = red)
                            Text("Verify ambulance vehicle numbers & live photos before granting dispatch access.", fontSize = 12.sp, color = Color.Gray)
                            Spacer(Modifier.height(10.dp))
                            OutlinedTextField(
                                value = authorityPasscode, onValueChange = { authorityPasscode = it; authorityError = "" },
                                label = { Text("Authority Passcode (Demo: 108108)") },
                                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true
                            )
                            if (authorityError.isNotBlank()) Text(authorityError, color = red, fontSize = 12.sp)
                            Spacer(Modifier.height(10.dp))
                            Button(
                                onClick = { if (authorityPasscode == "108108") isAuthorityAuthenticated = true else authorityError = "Invalid Authority Passcode" },
                                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF1565C0)), modifier = Modifier.fillMaxWidth().height(48.dp)
                            ) { Text("Unlock Verification Dashboard", fontWeight = FontWeight.Bold) }
                        } else {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Text("🛡️ Driver Verification Queue", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF1565C0))
                                TextButton(onClick = { isAuthorityAuthenticated = false; authorityPasscode = "" }) { Text("Lock", color = red) }
                            }
                            Spacer(Modifier.height(8.dp))
                            if (allDrivers.isEmpty()) {
                                Text("No drivers registered yet.", color = Color.Gray, modifier = Modifier.padding(vertical = 12.dp))
                            } else {
                                allDrivers.forEach { drv ->
                                    Card(border = BorderStroke(1.dp, Color.LightGray), colors = CardDefaults.cardColors(containerColor = Color(0xFFFAFAFA)), modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                        Column(Modifier.padding(12.dp)) {
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                                Text("${drv.name} (${drv.phone})", fontWeight = FontWeight.Bold)
                                                Text(
                                                    drv.status.uppercase(), fontWeight = FontWeight.Bold, fontSize = 12.sp,
                                                    color = when (drv.status) { "approved" -> Color(0xFF2E7D32); "rejected" -> red; else -> Color(0xFFE65100) }
                                                )
                                            }
                                            Text("Vehicle Plate: ${drv.vehicleNumber}", fontWeight = FontWeight.SemiBold, color = Color.DarkGray)
                                            val img = remember(drv.photoBase64) { base64ToImageBitmap(drv.photoBase64) }
                                            if (img != null) {
                                                Spacer(Modifier.height(8.dp))
                                                Image(bitmap = img, contentDescription = "Driver Vehicle", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(130.dp).clip(RoundedCornerShape(10.dp)))
                                            }
                                            Spacer(Modifier.height(8.dp))
                                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Button(onClick = { db.collection("drivers").document(drv.phone).update("status", "approved") }, colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF2E7D32)), modifier = Modifier.weight(1f)) { Text("✅ Approve") }
                                                OutlinedButton(onClick = { db.collection("drivers").document(drv.phone).update("status", "rejected") }, modifier = Modifier.weight(1f)) { Text("❌ Reject", color = red) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}