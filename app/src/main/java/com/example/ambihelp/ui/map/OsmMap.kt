package com.example.ambihelp.ui.map

import android.graphics.Color as AndroidColor
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.example.ambihelp.configureOsmdroid
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.CopyrightOverlay

private const val PUNE_LATITUDE = 18.5204
private const val PUNE_LONGITUDE = 73.8567
private const val PUNE_ZOOM = 14.0

@Composable
fun OsmMap(
    bottomOverlayPx: Int,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val activity = context as? ComponentActivity
    val copyrightOverlay = remember(context) {
        CopyrightOverlay(context).apply {
            setAlignBottom(true)
            setTextSize(11)
            setTextColor(AndroidColor.parseColor("#CC1A1A1A"))
        }
    }
    val mapView = remember(context) {
        configureOsmdroid(context)
        MapView(context).apply {
            if (isInEditMode) return@apply
            setTileSource(TileSourceFactory.MAPNIK)
            setMultiTouchControls(true)
            setTilesScaledToDpi(true)
            zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
            setMinZoomLevel(4.0)
            setMaxZoomLevel(19.0)
            controller.setZoom(PUNE_ZOOM)
            controller.setCenter(GeoPoint(PUNE_LATITUDE, PUNE_LONGITUDE))
            overlays.add(copyrightOverlay)
        }
    }

    LaunchedEffect(bottomOverlayPx) {
        val density = context.resources.displayMetrics.density
        copyrightOverlay.setOffset((16 * density).toInt(), bottomOverlayPx + (8 * density).toInt())
        mapView.invalidate()
    }

    if (activity != null && !mapView.isInEditMode) {
        DisposableEffect(activity, mapView) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    else -> Unit
                }
            }
            activity.lifecycle.addObserver(observer)
            if (activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                mapView.onResume()
            }
            onDispose {
                activity.lifecycle.removeObserver(observer)
                mapView.onPause()
                mapView.onDetach()
            }
        }
    }

    AndroidView(
        factory = { mapView },
        modifier = modifier,
    )
}
