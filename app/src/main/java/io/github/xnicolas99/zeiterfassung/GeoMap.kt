package io.github.xnicolas99.zeiterfassung

import android.view.MotionEvent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.maplibre.android.MapLibre
import org.maplibre.android.annotations.MarkerOptions
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapView

internal data class Pin(val lat: Double, val lon: Double, val title: String)

/** No map requests until the user explicitly opens the online view. */
@Suppress("DEPRECATION")
@Composable
internal fun GeoMap(pins: List<Pin>, onPick: ((Double, Double) -> Unit)? = null) {
    var opened by remember { mutableStateOf(false) }
    if (!opened) {
        Text("Beim Öffnen lädt OpenFreeMap den sichtbaren Kartenausschnitt online. Der Anbieter erhält dabei deine IP-Adresse und die angefragten Kartenbereiche.",
            style = MaterialTheme.typography.bodySmall)
        Action(if (onPick != null) "Ort auf Karte wählen" else "Onlinekarte anzeigen") { opened = true }
        return
    }
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val currentPick by rememberUpdatedState(onPick)
    val mapView = remember {
        runCatching {
            MapLibre.getInstance(ctx)
            object : MapView(ctx) {
                override fun dispatchTouchEvent(event: MotionEvent): Boolean {
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        parent?.requestDisallowInterceptTouchEvent(true)
                    }
                    return super.dispatchTouchEvent(event)
                }
            }.apply {
                onCreate(null)
                contentDescription = "Interaktive Arbeitsortkarte"
                isFocusable = true
            }
        }.getOrNull()
    }
    if (mapView != null) {
        DisposableEffect(mapView, owner) {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> mapView.onStart()
                    Lifecycle.Event.ON_RESUME -> mapView.onResume()
                    Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                    Lifecycle.Event.ON_STOP -> mapView.onStop()
                    else -> Unit
                }
            }
            // The callback text may include a URL. Record a fixed label once per open map.
            var reported = false
            val failure = MapView.OnDidFailLoadingMapListener { _ ->
                if (!reported) {
                    reported = true
                    diagnose(ctx, DiagnosticEvent.GEO_MAP_FAILED)
                }
            }
            mapView.addOnDidFailLoadingMapListener(failure)
            owner.lifecycle.addObserver(observer)
            mapView.getMapAsync { map ->
                map.setStyle("https://tiles.openfreemap.org/styles/liberty")
                map.addOnMapClickListener {
                    currentPick?.invoke(it.latitude, it.longitude)
                    currentPick != null
                }
            }
            onDispose {
                mapView.removeOnDidFailLoadingMapListener(failure)
                owner.lifecycle.removeObserver(observer)
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
                if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
                mapView.onDestroy()
            }
        }
        AndroidView(factory = { mapView }, modifier = Modifier.fillMaxWidth().height(315.dp))
        LaunchedEffect(pins, mapView) {
            mapView.getMapAsync { map ->
                val points = pins.map { LatLng(it.lat, it.lon) }
                map.clear()
                map.addMarkers(pins.mapIndexed { i, p -> MarkerOptions().position(points[i]).title(p.title) })
                val first = points.firstOrNull()
                when {
                    first == null -> map.moveCamera(CameraUpdateFactory.newLatLngZoom(LatLng(51.0, 10.0), 4.5))
                    points.all { it.distanceTo(first) < 400 } ->
                        map.moveCamera(CameraUpdateFactory.newLatLngZoom(first, 14.0))
                    else -> map.moveCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(points).build(), 72))
                }
            }
        }
        Text(buildAnnotatedString {
            withLink(LinkAnnotation.Url("https://openfreemap.org/")) { append("OpenFreeMap") }
            append(" · ")
            withLink(LinkAnnotation.Url("https://openmaptiles.org/")) { append("OpenMapTiles") }
            append(" · ")
            withLink(LinkAnnotation.Url("https://www.openstreetmap.org/copyright")) { append("© OpenStreetMap contributors") }
        }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        if (onPick != null) {
            MapCenterAction {
                mapView.getMapAsync { map ->
                    map.cameraPosition.target?.let { currentPick?.invoke(it.latitude, it.longitude) }
                }
            }
        }
    } else {
        LaunchedEffect(Unit) { diagnose(ctx, DiagnosticEvent.GEO_MAP_FAILED) }
        Text("Kartenansicht auf diesem Gerät nicht verfügbar.")
    }
    Action("Karte schließen") { opened = false }
}

@Composable
internal fun MapCenterAction(choose: () -> Unit) {
    Text("Tippe auf einen Ort oder übernimm die Kartenmitte. Du kannst die Koordinaten auch direkt eingeben.")
    Action("Kartenmitte als Arbeitsort übernehmen", choose)
}
