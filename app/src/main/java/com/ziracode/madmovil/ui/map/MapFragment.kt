package com.ziracode.madmovil.ui.map

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import androidx.activity.result.contract.ActivityResultContracts
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.graphics.PathParser
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.data.LocationSource
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.databinding.FragmentMapBinding
import com.ziracode.madmovil.domain.Arrival
import com.ziracode.madmovil.domain.LatLon
import com.ziracode.madmovil.domain.LineColors
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.ui.common.ModeIcon
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.stop.StopActivity
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.module.http.HttpRequestUtil
import org.maplibre.android.style.expressions.Expression
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.Property
import org.maplibre.android.style.layers.PropertyFactory
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.Feature
import org.maplibre.geojson.FeatureCollection
import org.maplibre.geojson.LineString
import org.maplibre.geojson.Point
import java.time.Instant
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The map: route of a line, stops near you, or the vehicles coming to a
 * stop. Hosted by [MapActivity], by the home screen's Map tab and, on wide
 * tablets, beside the stop and line screens ([MapPaneHost]). Tiles and
 * styles come only from tiles.madmovil.es (own PMTiles).
 * The map itself is not readable by TalkBack: its description sums it up,
 * and every stop on it is also in a list elsewhere in the app.
 */
class MapFragment : Fragment() {

    private var _binding: FragmentMapBinding? = null
    private val binding get() = _binding!!
    private val appGraph get() = requireContext().appGraph

    /** Where the map lives. Not a whole screen: no back button, and the host handles insets. */
    enum class Host { SCREEN, TAB, PANE }

    private val host: Host get() = Host.valueOf(requireArguments().getString(ARG_HOST, Host.SCREEN.name))

    /** The screen beside a pane, which hands over its board or line. */
    private val paneHost: MapPaneHost? get() = if (host == Host.PANE) activity as? MapPaneHost else null
    private var map: MapLibreMap? = null
    private var style: Style? = null

    private val viewModel: MapViewModel by lazy {
        val mode = modeFrom(requireArguments())
        val g = appGraph
        val factory = viewModelFactory {
            initializer { MapViewModel(mode, g.linesRepository, g.search, g.stops, g.location, fed = host == Host.PANE) }
        }
        ViewModelProvider(this, factory)[MapViewModel::class.java]
    }

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> viewModel.onPermissionResult(result.values.any { it }) }

    /** What the user tapped on the map. */
    private sealed interface Selection {
        data class OfStop(val stop: StopRef, val name: String, val subtitle: String, val position: LatLon) : Selection
        data class OfVehicle(val arrival: Arrival, val position: LatLon) : Selection
    }

    private var selection: Selection? = null
    private var framed = -1
    private var palette = LinePalette.EMPTY
    private var last: MapUiState? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        // Before inflating the MapView. Our own OkHttp client: no device id to the tile host.
        MapLibre.getInstance(requireContext().applicationContext)
        HttpRequestUtil.setOkHttpClient(appGraph.tilesHttp)
        _binding = FragmentMapBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.mapView.onCreate(savedInstanceState)
        if (host == Host.SCREEN) {
            ViewCompat.setOnApplyWindowInsetsListener(binding.root) { v, insets ->
                val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
                v.updatePadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }

        binding.backButton.isVisible = host == Host.SCREEN
        binding.backButton.setOnClickListener { requireActivity().finish() }
        // A route pane: the line screen beside it already names the line and switches direction.
        binding.headerCard.isVisible = !(host == Host.PANE && viewModel.mode is MapMode.Route)
        binding.directionButton.setOnClickListener {
            selection = null
            viewModel.otherDirection()
        }
        binding.locateButton.isVisible = viewModel.mode == MapMode.Nearby
        binding.locateButton.setOnClickListener { askLocation() }
        binding.stopButton.setOnClickListener { centreOnStop() }
        binding.searchHereButton.setOnClickListener { searchHere() }
        binding.selectionClose.setOnClickListener { select(null) }
        binding.selectionCard.setOnClickListener { openSelection() }

        binding.mapView.getMapAsync { m ->
            map = m
            m.uiSettings.apply {
                isAttributionEnabled = true
                isLogoEnabled = true
                attributionGravity = Gravity.BOTTOM or Gravity.START
                logoGravity = Gravity.BOTTOM or Gravity.START
            }
            m.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
                .target(LatLng(SOL.latitude, SOL.longitude))
                .zoom(START_ZOOM)
                .build()
            m.addOnMapClickListener { point -> onMapTap(m, point) }
            m.addOnCameraIdleListener { updateSearchHere() }
            m.setStyle(Style.Builder().fromUri(styleUrl())) { loaded ->
                style = loaded
                addLayers(loaded)
                last?.let(::render)
            }
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { appGraph.lines.ensureLoaded() }
                launch {
                    combine(viewModel.state, appGraph.lines.palette) { s, p -> s to p }
                        .collect { (s, p) ->
                            palette = p
                            render(s)
                        }
                }
                val pane = paneHost
                if (pane != null) {
                    launch { pane.paneBoards().collect { board -> board?.let(viewModel::showBoard) } }
                    launch { pane.paneRoute().collect { route -> route?.let { (line, dir) -> viewModel.showRoute(line, dir) } } }
                } else if (viewModel.mode is MapMode.Stop) {
                    launch { viewModel.pollBoardWhileVisible() }
                }
                if (viewModel.mode is MapMode.Stop) launch { viewModel.followMeWhileVisible() }
            }
        }
    }

    private fun styleUrl(): String {
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        return if (night) STYLE_DARK else STYLE_LIGHT
    }

    // —— Layers ——————————————————————————————————————————————————————————————

    private fun addLayers(style: Style) {
        listOf(SRC_ROUTE, SRC_STOPS, SRC_VEHICLES, SRC_ME, SRC_PIN).forEach {
            style.addSource(GeoJsonSource(it, FeatureCollection.fromFeatures(emptyList())))
        }
        val surface = themeColor(com.google.android.material.R.attr.colorSurface)
        style.addLayer(
            LineLayer(LAYER_ROUTE_CASING, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(surface),
                PropertyFactory.lineWidth(8f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        style.addLayer(
            LineLayer(LAYER_ROUTE, SRC_ROUTE).withProperties(
                PropertyFactory.lineColor(Expression.toColor(Expression.get(P_COLOR))),
                PropertyFactory.lineWidth(4.5f),
                PropertyFactory.lineCap(Property.LINE_CAP_ROUND),
                PropertyFactory.lineJoin(Property.LINE_JOIN_ROUND),
            ),
        )
        style.addLayer(
            CircleLayer(LAYER_SELECTED, SRC_STOPS).withProperties(
                PropertyFactory.circleRadius(Expression.sum(Expression.get(P_RADIUS), Expression.literal(6f))),
                PropertyFactory.circleColor(Expression.toColor(Expression.get(P_COLOR))),
                PropertyFactory.circleOpacity(0.3f),
            ).withFilter(Expression.eq(Expression.get(P_ID), Expression.literal(""))),
        )
        style.addLayer(
            CircleLayer(LAYER_STOPS, SRC_STOPS).withProperties(
                PropertyFactory.circleRadius(Expression.get(P_RADIUS)),
                PropertyFactory.circleColor(Expression.toColor(Expression.get(P_FILL))),
                PropertyFactory.circleStrokeColor(Expression.toColor(Expression.get(P_RING))),
                PropertyFactory.circleStrokeWidth(Expression.get(P_STROKE)),
            ),
        )
        // Stations carry their letter (M, C, ML): colour is never the only clue.
        style.addLayer(
            SymbolLayer(LAYER_STOP_GLYPHS, SRC_STOPS).withProperties(
                PropertyFactory.textField(Expression.get(P_GLYPH)),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(10f),
                PropertyFactory.textColor(android.graphics.Color.WHITE),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ).withFilter(Expression.neq(Expression.get(P_GLYPH), Expression.literal(""))),
        )
        style.addLayer(
            CircleLayer(LAYER_ME_HALO, SRC_ME).withProperties(
                PropertyFactory.circleRadius(16f),
                PropertyFactory.circleColor(ME_COLOR),
                PropertyFactory.circleOpacity(0.2f),
            ),
        )
        style.addLayer(
            CircleLayer(LAYER_ME, SRC_ME).withProperties(
                PropertyFactory.circleRadius(7f),
                PropertyFactory.circleColor(ME_COLOR),
                PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                PropertyFactory.circleStrokeWidth(2.5f),
            ),
        )
        style.addLayer(
            CircleLayer(LAYER_VEHICLES, SRC_VEHICLES).withProperties(
                PropertyFactory.circleRadius(13f),
                PropertyFactory.circleColor(Expression.toColor(Expression.get(P_COLOR))),
                PropertyFactory.circleStrokeColor(android.graphics.Color.WHITE),
                PropertyFactory.circleStrokeWidth(2f),
            ),
        )
        style.addLayer(
            SymbolLayer(LAYER_VEHICLE_LABELS, SRC_VEHICLES).withProperties(
                PropertyFactory.textField(Expression.get(P_LABEL)),
                PropertyFactory.textFont(arrayOf("Noto Sans Medium")),
                PropertyFactory.textSize(11f),
                PropertyFactory.textColor(Expression.toColor(Expression.get(P_TEXT))),
                PropertyFactory.textAllowOverlap(true),
                PropertyFactory.textIgnorePlacement(true),
            ),
        )
        // The stop of a stop map: a pin above everything, vehicles included.
        (viewModel.mode as? MapMode.Stop)?.let { mode ->
            style.addImage(IMG_PIN, pinBitmap(LineColors.network(networkOf(mode.stop))))
            style.addLayer(
                SymbolLayer(LAYER_PIN, SRC_PIN).withProperties(
                    PropertyFactory.iconImage(IMG_PIN),
                    PropertyFactory.iconAnchor(Property.ICON_ANCHOR_BOTTOM),
                    PropertyFactory.iconAllowOverlap(true),
                    PropertyFactory.iconIgnorePlacement(true),
                ),
            )
        }
    }

    /** The location_on symbol in the network tone, with a white outline and a white dot. */
    private fun pinBitmap(color: Int): Bitmap {
        val path = PathParser.createPathFromPathData(PIN_PATH)
        val outline = 56f // viewport units
        val scale = dp(PIN_HEIGHT_DP) / (PIN_BOX_HEIGHT + outline)
        val bitmap = Bitmap.createBitmap(
            ((PIN_BOX_WIDTH + outline) * scale).roundToInt(),
            ((PIN_BOX_HEIGHT + outline) * scale).roundToInt(),
            Bitmap.Config.ARGB_8888,
        )
        Canvas(bitmap).apply {
            scale(scale, scale)
            translate(outline / 2 - PIN_BOX_LEFT, outline / 2 - PIN_BOX_TOP)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = outline
            paint.strokeJoin = Paint.Join.ROUND
            paint.color = android.graphics.Color.WHITE
            drawPath(path, paint)
            paint.style = Paint.Style.FILL
            paint.color = color or 0xFF000000.toInt()
            drawPath(path, paint)
            paint.color = android.graphics.Color.WHITE
            drawCircle(480f, 400f, 84f, paint)
        }
        return bitmap
    }

    private fun setFeatures(source: String, features: List<Feature>) {
        style?.getSourceAs<GeoJsonSource>(source)?.setGeoJson(FeatureCollection.fromFeatures(features))
    }

    // —— Rendering ———————————————————————————————————————————————————————————

    private fun render(s: MapUiState) {
        last = s
        renderHeader(s)
        renderMessage(s)
        binding.progress.isVisible = s.loading || s.locating
        binding.stopButton.isVisible = viewModel.mode is MapMode.Stop && s.stopPosition != null
        if (style == null) return

        val pin = mutableListOf<Feature>()
        val stops = mutableListOf<Feature>()
        val route = mutableListOf<Feature>()
        val vehicles = mutableListOf<Feature>()
        val frame = mutableListOf<LatLon>()

        when (val mode = viewModel.mode) {
            is MapMode.Route -> s.line?.directions?.getOrNull(s.direction)?.let { dir ->
                val color = hex(lineColor(mode.label, s.line.network))
                dir.path.forEach { piece ->
                    route += Feature.fromGeometry(LineString.fromLngLats(piece.map(::point))).also { it.addStringProperty(P_COLOR, color) }
                    frame += piece
                }
                dir.stops.forEachIndexed { i, stop ->
                    val pos = stop.position ?: return@forEachIndexed
                    val end = i == 0 || i == dir.stops.lastIndex
                    stops += stopFeature(stop.stop, stop.name, getString(R.string.map_stop_order, i + 1, dir.stops.size), pos, color, onRoute = true, end = end)
                    frame += pos
                }
            }
            MapMode.Nearby -> s.nearby?.forEach { stop ->
                val pos = stop.position ?: return@forEach
                val network = stop.mainNetwork
                val subtitle = listOfNotNull(
                    Display.networkNameOrCrtm(requireContext(), network),
                    getString(R.string.map_stop_code, stop.stop.code),
                ).joinToString(" · ")
                stops += stopFeature(stop.stop, stop.name, subtitle, pos, hex(LineColors.network(network)), onRoute = false)
                frame += pos
            }
            is MapMode.Stop -> {
                s.stopPosition?.let { pos ->
                    val network = networkOf(mode.stop)
                    pin += stopFeature(mode.stop, mode.name ?: mode.stop.code, Display.stopFamily(requireContext(), mode.stop), pos, hex(LineColors.network(network)), onRoute = false, end = true)
                }
                frame += stopFrame(s.stopPosition, vehicleArrivals(s).map { it.second }, s.me)
                vehicleArrivals(s).forEach { (arrival, pos) ->
                    val chip = LineColors.chip(arrival.line, arrival.network, palette)
                    vehicles += Feature.fromGeometry(point(pos)).also {
                        it.addStringProperty(P_ID, vehicleId(arrival))
                        it.addStringProperty(P_LABEL, Display.lineLabel(arrival.line, arrival.network, palette))
                        it.addStringProperty(P_COLOR, hex(chip.background))
                        it.addStringProperty(P_TEXT, hex(chip.text))
                    }
                }
            }
        }
        s.me?.let { setFeatures(SRC_ME, listOf(Feature.fromGeometry(point(it)))) }
        setFeatures(SRC_ROUTE, route)
        setFeatures(SRC_STOPS, stops)
        setFeatures(SRC_VEHICLES, vehicles)
        setFeatures(SRC_PIN, pin)
        refreshSelection(s)

        if (s.frame != framed) {
            framed = s.frame
            frameCamera(frame + listOfNotNull(s.me.takeIf { viewModel.mode == MapMode.Nearby }))
        }
        binding.mapView.contentDescription = describe(s, stops.size, vehicles.size)
        updateSearchHere()
    }

    private fun renderHeader(s: MapUiState) {
        when (val mode = viewModel.mode) {
            is MapMode.Route -> {
                binding.lineChip.isVisible = true
                Display.paintLineChip(binding.lineChip, mode.label, mode.network, palette)
                val dir = s.line?.directions?.getOrNull(s.direction)
                binding.title.text = dir?.let { getString(R.string.towards, Display.place(it.headsign)) } ?: (s.line?.name?.let(Display::place) ?: "")
                binding.subtitle.text = when {
                    dir == null -> Display.networkNameOrCrtm(requireContext(), mode.network)
                    dir.path.isEmpty() -> getString(R.string.map_no_route)
                    else -> resources.getQuantityString(R.plurals.map_stops, dir.stops.size, dir.stops.size)
                }
                binding.directionButton.isVisible = (s.line?.directions?.size ?: 0) > 1
            }
            MapMode.Nearby -> {
                binding.title.text = getString(R.string.map_title_nearby)
                binding.subtitle.text = s.nearby?.let { resources.getQuantityString(R.plurals.map_stops, it.size, it.size) } ?: ""
                binding.subtitle.isVisible = s.nearby != null
            }
            is MapMode.Stop -> {
                binding.title.text = mode.name ?: s.board?.stopName ?: mode.stop.code
                // A stop pane sits under the stop's own header: the status line is enough.
                binding.title.isVisible = host != Host.PANE
                val count = vehicleArrivals(s).size
                val status = when {
                    s.board == null -> Display.stopFamily(requireContext(), mode.stop)
                    count == 0 -> getString(R.string.map_no_vehicles)
                    else -> resources.getQuantityString(R.plurals.map_vehicles, count, count, Display.clock(s.board.fetchedAt))
                }
                val away = if (s.me != null && s.stopPosition != null) distanceFromYou(distanceM(s.me, s.stopPosition)) else null
                val text = listOfNotNull(status, away).joinToString(" · ")
                // The subtitle is a live region: only touch it when the words change.
                if (binding.subtitle.text?.toString() != text) binding.subtitle.text = text
            }
        }
    }

    /** One message at a time: a problem with the data, else a problem with the location. */
    private fun renderMessage(s: MapUiState) {
        val problem = s.problem
        val (text, action) = when {
            problem != null && !(viewModel.mode is MapMode.Stop && s.board != null) ->
                Display.problemShort(requireContext(), problem) to (if (problem is ApiResult.RateLimited) null else getString(R.string.retry))
            // Once an area was searched the hint has done its job; the locate button stays.
            s.locationIssue == LocationIssue.NO_PERMISSION && viewModel.mode == MapMode.Nearby && s.nearby == null ->
                getString(R.string.map_location_denied) to getString(R.string.nearby_use_location)
            s.locationIssue == LocationIssue.DISABLED -> getString(R.string.map_location_off) to getString(R.string.retry)
            s.locationIssue == LocationIssue.NOT_FOUND -> getString(R.string.map_no_location) to getString(R.string.retry)
            s.nearby != null && s.nearby.isEmpty() && !s.loading -> getString(R.string.map_no_stops) to null
            else -> null to null
        }
        binding.messageCard.isVisible = text != null
        binding.messageText.text = text
        binding.messageAction.isVisible = action != null
        binding.messageAction.text = action
        binding.messageAction.setOnClickListener {
            when {
                problem != null -> retry()
                else -> askLocation()
            }
        }
    }

    private fun retry() {
        when (viewModel.mode) {
            is MapMode.Route -> viewModel.loadRoute()
            MapMode.Nearby -> searchHere()
            is MapMode.Stop -> Unit // the board poll retries on its own
        }
    }

    private fun vehicleArrivals(s: MapUiState): List<Pair<Arrival, LatLon>> =
        s.board?.arrivals.orEmpty()
            .mapNotNull { a -> a.vehiclePosition?.let { a to it } }
            .distinctBy { (a, pos) -> "${a.line}|$pos" }

    /**
     * A stop on the map. Along a route: white dots ringed in the line colour,
     * the two ends filled. Anywhere else: filled in the network tone with a
     * white ring; stations bigger and lettered, bus stops small.
     */
    private fun stopFeature(
        stop: StopRef,
        name: String,
        subtitle: String,
        pos: LatLon,
        color: String,
        onRoute: Boolean,
        end: Boolean = false,
    ): Feature = Feature.fromGeometry(point(pos)).also {
        val glyph = if (onRoute) "" else glyph(networkOf(stop))
        it.addStringProperty(P_ID, stop.favoriteId)
        it.addStringProperty(P_NAME, name)
        it.addStringProperty(P_SUBTITLE, subtitle)
        it.addStringProperty(P_COLOR, color)
        it.addStringProperty(P_GLYPH, glyph)
        when {
            onRoute && !end -> {
                it.addStringProperty(P_FILL, "#FFFFFF")
                it.addStringProperty(P_RING, color)
                it.addNumberProperty(P_RADIUS, 4f)
                it.addNumberProperty(P_STROKE, 2f)
            }
            else -> {
                it.addStringProperty(P_FILL, color)
                it.addStringProperty(P_RING, "#FFFFFF")
                it.addNumberProperty(P_RADIUS, if (glyph.isNotEmpty()) 9f else if (end) 6.5f else 5.5f)
                it.addNumberProperty(P_STROKE, 1.5f)
            }
        }
    }

    private fun glyph(network: Network): String = ModeIcon.letter(network).orEmpty()

    // —— Camera ——————————————————————————————————————————————————————————————

    private fun frameCamera(points: List<LatLon>) {
        val m = map ?: return
        val pad = dp(64)
        val top = binding.mapView.height / 5
        when {
            points.isEmpty() -> Unit
            points.distinct().size == 1 ->
                m.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(points[0].latitude, points[0].longitude), POINT_ZOOM))
            else -> {
                val bounds = LatLngBounds.Builder().includes(points.map { LatLng(it.latitude, it.longitude) }).build()
                m.animateCamera(CameraUpdateFactory.newLatLngBounds(bounds, pad, top + pad, pad, pad * 2))
            }
        }
    }

    /**
     * What a stop map frames: the stop in the middle, with the vehicles within
     * [FRAME_RADIUS_M] (and their mirror images, so the stop stays centred),
     * never closer than [FRAME_MIN_M] around it. A train 30 km away is still
     * drawn, just not framed. You are framed too within
     * [MapViewModel.NEAR_STOP_M]. Without the stop's position, all the vehicles.
     */
    private fun stopFrame(stop: LatLon?, vehicles: List<LatLon>, me: LatLon?): List<LatLon> {
        if (stop == null) return vehicles
        val near = vehicles.filter { distanceM(stop, it) <= FRAME_RADIUS_M } +
            listOfNotNull(me?.takeIf { distanceM(stop, it) <= MapViewModel.NEAR_STOP_M })
        val dLat = FRAME_MIN_M / 111_320.0
        val dLon = dLat / cos(stop.latitude * Math.PI / 180)
        return listOf(
            stop,
            LatLon(stop.latitude + dLat, stop.longitude + dLon),
            LatLon(stop.latitude - dLat, stop.longitude - dLon),
        ) + near + near.map { LatLon(2 * stop.latitude - it.latitude, 2 * stop.longitude - it.longitude) }
    }

    /**
     * "350 m from you": steps of 50 m under 1 km and of 100 m above, so the
     * header (read by TalkBack) changes about every half minute on foot.
     */
    private fun distanceFromYou(metres: Double): String {
        val rounded = ((metres / 50).roundToInt() * 50).coerceAtLeast(50)
        if (rounded < 1000) return getString(R.string.map_from_you_m, rounded)
        val km = (metres / 100).roundToInt() / 10.0
        return getString(R.string.map_from_you_km, java.text.NumberFormat.getInstance().apply { maximumFractionDigits = 1 }.format(km))
    }

    private fun centreOnStop() {
        val pos = last?.stopPosition ?: return
        map?.animateCamera(CameraUpdateFactory.newLatLngZoom(LatLng(pos.latitude, pos.longitude), STOP_ZOOM))
    }

    // —— Tap and selection ——————————————————————————————————————————————————

    private fun onMapTap(m: MapLibreMap, point: LatLng): Boolean {
        val p = m.projection.toScreenLocation(point)
        val r = dp(24).toFloat()
        val rect = RectF(p.x - r, p.y - r, p.x + r, p.y + r)
        // The pin is drawn on top, so it wins over a vehicle under it.
        val pinned = m.queryRenderedFeatures(rect, LAYER_PIN).firstOrNull()
        val vehicle = if (pinned == null) m.queryRenderedFeatures(rect, LAYER_VEHICLES).firstOrNull() else null
        if (vehicle != null) {
            val id = vehicle.getStringProperty(P_ID)
            val hit = last?.let(::vehicleArrivals)?.firstOrNull { (a, _) -> vehicleId(a) == id }
            if (hit != null) {
                select(Selection.OfVehicle(hit.first, hit.second))
                return true
            }
        }
        val stop = pinned ?: m.queryRenderedFeatures(rect, LAYER_STOPS).minByOrNull { f ->
            val g = f.geometry() as? Point ?: return@minByOrNull Double.MAX_VALUE
            val s = m.projection.toScreenLocation(LatLng(g.latitude(), g.longitude()))
            (s.x - p.x) * (s.x - p.x) + (s.y - p.y) * (s.y - p.y).toDouble()
        }
        val g = stop?.geometry() as? Point
        if (stop != null && g != null) {
            select(
                Selection.OfStop(
                    StopRef.fromFavoriteId(stop.getStringProperty(P_ID)),
                    stop.getStringProperty(P_NAME),
                    stop.getStringProperty(P_SUBTITLE),
                    LatLon(g.latitude(), g.longitude()),
                ),
            )
            return true
        }
        select(null)
        return false
    }

    private fun select(next: Selection?) {
        selection = next
        val card = binding.selectionCard
        style?.getLayerAs<CircleLayer>(LAYER_SELECTED)?.setFilter(
            Expression.eq(Expression.get(P_ID), Expression.literal((next as? Selection.OfStop)?.stop?.favoriteId ?: "")),
        )
        card.isVisible = next != null
        when (next) {
            null -> Unit
            is Selection.OfStop -> {
                binding.selectionChip.isVisible = false
                binding.selectionTitle.text = next.name
                binding.selectionSubtitle.text = next.subtitle
                val opens = !isPaneStop(next.stop)
                binding.selectionOpen.isVisible = opens
                card.contentDescription = if (opens) {
                    getString(R.string.map_open_stop_a11y, next.name, next.subtitle)
                } else {
                    "${next.name}. ${next.subtitle}"
                }
            }
            is Selection.OfVehicle -> {
                val a = next.arrival
                binding.selectionChip.isVisible = true
                Display.paintLineChip(binding.selectionChip, a.line, a.network, palette)
                binding.selectionTitle.text = a.destination?.let { getString(R.string.towards, it) } ?: getString(R.string.map_vehicle)
                val now = Instant.now()
                binding.selectionSubtitle.text = Display.timeLeft(requireContext(), a, now)
                binding.selectionOpen.isVisible = false
                card.contentDescription = listOfNotNull(
                    getString(R.string.map_vehicle_a11y, Display.lineLabel(a.line, a.network, palette)),
                    binding.selectionTitle.text,
                    Display.timeLeftA11y(requireContext(), a, now),
                ).joinToString(". ")
            }
        }
    }

    /** Keeps the card in step with new data (vehicles move, a stop may vanish). */
    private fun refreshSelection(s: MapUiState) {
        when (val sel = selection) {
            is Selection.OfVehicle -> {
                val now = vehicleArrivals(s).firstOrNull { (a, _) -> vehicleId(a) == vehicleId(sel.arrival) }
                select(now?.let { Selection.OfVehicle(it.first, it.second) })
            }
            is Selection.OfStop -> select(sel)
            null -> Unit
        }
    }

    /** The stop a stop pane belongs to: its screen is already open beside the map. */
    private fun isPaneStop(stop: StopRef): Boolean =
        host == Host.PANE && (viewModel.mode as? MapMode.Stop)?.stop == stop

    private fun openSelection() {
        val sel = selection as? Selection.OfStop ?: return
        if (isPaneStop(sel.stop)) return
        startActivity(StopActivity.intent(requireContext(), sel.stop, sel.name))
    }

    // —— Near you ————————————————————————————————————————————————————————————

    private fun askLocation() {
        if (appGraph.location.hasPermission()) viewModel.locate() else locationPermission.launch(LocationSource.PERMISSIONS)
    }

    private fun searchHere() {
        val m = map ?: return
        val target = m.cameraPosition.target ?: return
        viewModel.searchHere(LatLon(target.latitude, target.longitude), visibleRadiusM(m))
    }

    /** Shown in "near you" once the map is somewhere not searched yet (and close enough). */
    private fun updateSearchHere() {
        val m = map
        val s = last
        val button = binding.searchHereButton
        if (m == null || s == null || viewModel.mode != MapMode.Nearby || s.loading || s.locating) {
            button.isVisible = false
            return
        }
        val target = m.cameraPosition.target
        val zoomedOut = m.cameraPosition.zoom < MIN_SEARCH_ZOOM
        val moved = target != null && s.searchedAt.let { at ->
            at == null || distanceM(at, LatLon(target.latitude, target.longitude)) > visibleRadiusM(m) / 2
        }
        button.isVisible = moved
        button.isEnabled = !zoomedOut
        button.text = getString(if (zoomedOut) R.string.map_zoom_in_to_search else R.string.map_search_here)
    }

    /** Half the shorter side of what is on screen, in metres (the API takes 250–1000 here). */
    private fun visibleRadiusM(m: MapLibreMap): Int {
        val b = m.projection.visibleRegion.latLngBounds
        val center = LatLon(b.center.latitude, b.center.longitude)
        val width = distanceM(LatLon(center.latitude, b.longitudeWest), LatLon(center.latitude, b.longitudeEast))
        val height = distanceM(LatLon(b.latitudeSouth, center.longitude), LatLon(b.latitudeNorth, center.longitude))
        return (min(width, height) / 2).roundToInt()
            .coerceIn(MapViewModel.MIN_RADIUS_M, MapViewModel.MAX_RADIUS_M)
    }

    // —— Helpers —————————————————————————————————————————————————————————————

    private fun describe(s: MapUiState, stops: Int, vehicles: Int): String = when (val mode = viewModel.mode) {
        is MapMode.Route -> resources.getQuantityString(
            R.plurals.map_a11y_route,
            stops,
            Display.lineLabel(mode.label, mode.network, palette),
            s.line?.directions?.getOrNull(s.direction)?.headsign ?: "",
            stops,
        )
        MapMode.Nearby -> resources.getQuantityString(R.plurals.map_a11y_nearby, stops, stops)
        is MapMode.Stop -> resources.getQuantityString(R.plurals.map_a11y_vehicles, vehicles, vehicles)
    }

    private fun lineColor(label: String, network: Network): Int = LineColors.chip(label, network, palette).background

    private fun networkOf(stop: StopRef): Network = when (stop) {
        is StopRef.Emt -> Network.EMT
        is StopRef.Crtm -> Network.fromCrtmStopCode(stop.code)
    }

    private fun vehicleId(a: Arrival) = "${a.line}|${a.destination}|${a.vehiclePosition}"

    private fun point(p: LatLon): Point = Point.fromLngLat(p.longitude, p.latitude)

    private fun hex(rgb: Int) = String.format("#%06X", rgb and 0xFFFFFF)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    private fun themeColor(attr: Int): Int {
        val value = TypedValue()
        requireContext().theme.resolveAttribute(attr, value, true)
        return value.data
    }

    // —— MapView lifecycle ————————————————————————————————————————————————————

    override fun onStart() {
        super.onStart()
        _binding?.mapView?.onStart()
    }

    override fun onResume() {
        super.onResume()
        _binding?.mapView?.onResume()
    }

    override fun onPause() {
        _binding?.mapView?.onPause()
        super.onPause()
    }

    override fun onStop() {
        _binding?.mapView?.onStop()
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        _binding?.mapView?.onSaveInstanceState(outState)
    }

    @Deprecated("Forwarded to the MapView")
    override fun onLowMemory() {
        @Suppress("DEPRECATION")
        super.onLowMemory()
        _binding?.mapView?.onLowMemory()
    }

    override fun onDestroyView() {
        binding.mapView.onDestroy()
        map = null
        style = null
        _binding = null
        super.onDestroyView()
    }

    companion object {
        private const val STYLE_LIGHT = "https://tiles.madmovil.es/styles/light.json"
        private const val STYLE_DARK = "https://tiles.madmovil.es/styles/dark.json"

        /** Puerta del Sol: where the map starts before anything is known. */
        private val SOL = LatLon(40.4169, -3.7035)
        private const val START_ZOOM = 14.0
        private const val POINT_ZOOM = 15.5
        private const val STOP_ZOOM = 16.5
        private const val FRAME_RADIUS_M = 3000
        private const val FRAME_MIN_M = 250

        /** Material Symbols Rounded "location_on" (filled), as in ic_location_on.xml. */
        private const val PIN_PATH = "M480,853Q466,853 452,848Q438,843 427,833Q362,773 312,716Q262,659 228.5,605.5Q195,552 177.5,502.5Q160,453 160,408Q160,258 256.5,169Q353,80 480,80Q607,80 703.5,169Q800,258 800,408Q800,453 782.5,502.5Q765,552 731.5,605.5Q698,659 648,716Q598,773 533,833Q522,843 508,848Q494,853 480,853ZM480,480Q513,480 536.5,456.5Q560,433 560,400Q560,367 536.5,343.5Q513,320 480,320Q447,320 423.5,343.5Q400,367 400,400Q400,433 423.5,456.5Q447,480 480,480Z"
        private const val PIN_BOX_LEFT = 160f
        private const val PIN_BOX_TOP = 80f
        private const val PIN_BOX_WIDTH = 640f
        private const val PIN_BOX_HEIGHT = 773f
        private const val PIN_HEIGHT_DP = 44
        private const val MIN_SEARCH_ZOOM = 13.5
        private const val ME_COLOR = 0xFF1A73E8.toInt()

        private const val SRC_ROUTE = "mm-route"
        private const val SRC_STOPS = "mm-stops"
        private const val SRC_VEHICLES = "mm-vehicles"
        private const val SRC_ME = "mm-me"
        private const val SRC_PIN = "mm-pin"
        private const val LAYER_PIN = "mm-pin"
        private const val IMG_PIN = "mm-pin"
        private const val LAYER_ROUTE_CASING = "mm-route-casing"
        private const val LAYER_ROUTE = "mm-route"
        private const val LAYER_SELECTED = "mm-stop-selected"
        private const val LAYER_STOPS = "mm-stops"
        private const val LAYER_STOP_GLYPHS = "mm-stop-glyphs"
        private const val LAYER_ME_HALO = "mm-me-halo"
        private const val LAYER_ME = "mm-me"
        private const val LAYER_VEHICLES = "mm-vehicles"
        private const val LAYER_VEHICLE_LABELS = "mm-vehicle-labels"

        private const val P_ID = "id"
        private const val P_NAME = "name"
        private const val P_SUBTITLE = "subtitle"
        private const val P_COLOR = "color"
        private const val P_FILL = "fill"
        private const val P_RING = "ring"
        private const val P_GLYPH = "glyph"
        private const val P_TEXT = "text"
        private const val P_LABEL = "label"
        private const val P_RADIUS = "r"
        private const val P_STROKE = "stroke"

        const val EXTRA_MODE = "mode"
        const val EXTRA_NETWORK = "network"
        const val EXTRA_LABEL = "label"
        const val EXTRA_ROUTE_ID = "route_id"
        const val EXTRA_DIRECTION = "direction"
        const val EXTRA_STOP_ID = "stop_id"
        const val EXTRA_STOP_NAME = "stop_name"
        private const val ARG_HOST = "host"

        /** [args]: the extras of a [MapActivity] intent (or none: the area around Sol). */
        fun newInstance(args: Bundle, host: Host) = MapFragment().apply {
            arguments = Bundle(args).apply { putString(ARG_HOST, host.name) }
        }

        /** Great-circle distance, good enough at city scale. */
        fun distanceM(a: LatLon, b: LatLon): Double {
            val k = Math.PI / 180
            val x = (b.longitude - a.longitude) * k * cos((a.latitude + b.latitude) / 2 * k)
            val y = (b.latitude - a.latitude) * k
            return kotlin.math.sqrt(x * x + y * y) * 6_371_000
        }

        private fun modeFrom(args: Bundle): MapMode = when (args.getString(EXTRA_MODE)) {
            "route" -> MapMode.Route(
                network = Network.valueOf(requireNotNull(args.getString(EXTRA_NETWORK))),
                label = requireNotNull(args.getString(EXTRA_LABEL)),
                routeId = args.getString(EXTRA_ROUTE_ID),
                direction = args.getInt(EXTRA_DIRECTION, 0),
            )
            "stop" -> MapMode.Stop(
                StopRef.fromFavoriteId(requireNotNull(args.getString(EXTRA_STOP_ID))),
                args.getString(EXTRA_STOP_NAME),
            )
            else -> MapMode.Nearby
        }
    }
}
