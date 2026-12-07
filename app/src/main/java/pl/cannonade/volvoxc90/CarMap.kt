package pl.cannonade.volvoxc90

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.Point

private const val STYLE_URL = "https://tiles.openfreemap.org/styles/liberty"

/**
 * Mapa OpenStreetMap: niebieski punkt = auto, czerwony = wybrany cel.
 * Przytrzymanie palca na mapie ustawia cel. [focus] zmienia się, gdy kamera ma polecieć do punktu.
 */
@Composable
fun CarMap(
    car: CarLocation?,
    target: Place?,
    focus: Pair<Double, Double>?,
    focusKey: Int,
    onLongPress: (Double, Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val mapView = remember {
        MapLibre.getInstance(ctx.applicationContext)
        MapView(ctx).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var carSrc by remember { mutableStateOf<GeoJsonSource?>(null) }
    var targetSrc by remember { mutableStateOf<GeoJsonSource?>(null) }
    val longPress by rememberUpdatedState(onLongPress)

    DisposableEffect(lifecycle) {
        val obs = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                else -> {}
            }
        }
        lifecycle.addObserver(obs)
        onDispose {
            lifecycle.removeObserver(obs)
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) mapView.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) mapView.onStop()
            mapView.onDestroy()
        }
    }

    LaunchedEffect(Unit) {
        mapView.getMapAsync { m ->
            m.uiSettings.isCompassEnabled = true
            m.uiSettings.isRotateGesturesEnabled = false
            // start: Polska, potem kamera leci do auta
            m.cameraPosition = CameraPosition.Builder().target(LatLng(52.0, 19.4)).zoom(5.0).build()
            m.addOnMapLongClickListener { p -> longPress(p.latitude, p.longitude); true }
            m.setStyle(Style.Builder().fromUri(STYLE_URL)) { style ->
                val t = GeoJsonSource("target", FeatureCollection.fromFeatures(emptyList<Feature>()))
                val c = GeoJsonSource("car", FeatureCollection.fromFeatures(emptyList<Feature>()))
                style.addSource(t)
                style.addSource(c)
                style.addLayer(
                    CircleLayer("target-dot", "target").withProperties(
                        PropertyFactory.circleRadius(9f),
                        PropertyFactory.circleColor("#E53935"),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(3f),
                    )
                )
                style.addLayer(
                    CircleLayer("car-halo", "car").withProperties(
                        PropertyFactory.circleRadius(20f),
                        PropertyFactory.circleColor("#1E88E5"),
                        PropertyFactory.circleOpacity(0.2f),
                    )
                )
                style.addLayer(
                    CircleLayer("car-dot", "car").withProperties(
                        PropertyFactory.circleRadius(10f),
                        PropertyFactory.circleColor("#1E88E5"),
                        PropertyFactory.circleStrokeColor("#FFFFFF"),
                        PropertyFactory.circleStrokeWidth(3f),
                    )
                )
                carSrc = c
                targetSrc = t
            }
            map = m
        }
    }

    LaunchedEffect(car, carSrc) {
        val src = carSrc ?: return@LaunchedEffect
        if (car == null) src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        else src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(car.lon, car.lat)))
    }

    LaunchedEffect(target, targetSrc) {
        val src = targetSrc ?: return@LaunchedEffect
        if (target == null) src.setGeoJson(FeatureCollection.fromFeatures(emptyList<Feature>()))
        else src.setGeoJson(Feature.fromGeometry(Point.fromLngLat(target.lon, target.lat)))
    }

    LaunchedEffect(focusKey, map) {
        val m = map ?: return@LaunchedEffect
        val f = focus ?: return@LaunchedEffect
        m.animateCamera(
            CameraUpdateFactory.newCameraPosition(
                CameraPosition.Builder().target(LatLng(f.first, f.second)).zoom(15.0).build()
            ),
            900,
        )
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
