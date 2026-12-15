package com.ziracode.madmovil

import androidx.activity.enableEdgeToEdge
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.recyclerview.widget.DefaultItemAnimator
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.navigation.NavigationBarView
import com.google.android.material.navigationrail.NavigationRailView
import com.google.android.material.snackbar.Snackbar
import com.ziracode.madmovil.data.LocationSource
import com.ziracode.madmovil.data.api.ApiResult
import com.ziracode.madmovil.databinding.ActivityMainBinding
import com.ziracode.madmovil.domain.Favorite
import com.ziracode.madmovil.domain.LinePalette
import com.ziracode.madmovil.domain.Recent
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.common.Display
import com.ziracode.madmovil.ui.home.FavoriteBoard
import com.ziracode.madmovil.ui.home.FavoriteEditSheet
import com.ziracode.madmovil.ui.home.HomeAdapter
import com.ziracode.madmovil.ui.home.HomeAdapter.MessageAction
import com.ziracode.madmovil.ui.home.HomeAdapter.Row
import com.ziracode.madmovil.ui.home.HomeViewModel
import com.ziracode.madmovil.ui.home.NearbyState
import com.ziracode.madmovil.ui.line.LineActivity
import com.ziracode.madmovil.ui.map.MapActivity
import com.ziracode.madmovil.ui.map.MapFragment
import com.ziracode.madmovil.ui.map.MapSupport
import com.ziracode.madmovil.ui.search.SearchActivity
import com.ziracode.madmovil.ui.settings.SettingsActivity
import com.ziracode.madmovil.ui.stop.StopActivity
import com.ziracode.madmovil.widget.FavoriteStopWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Home: a search bar on top and three destinations in the bottom bar.
 * Favourites (next arrivals, refreshed every minute), Nearby (located only
 * when that tab is opened) and the map of the area.
 */
class MainActivity : AppCompatActivity(), HomeAdapter.Callbacks {

    private lateinit var binding: ActivityMainBinding

    /** Bottom bar on phones, rail on tablets (`layout-sw600dp`). */
    private val nav: NavigationBarView get() = binding.nav as NavigationBarView
    private val favoritesAdapter = HomeAdapter(this)
    private val nearbyAdapter = HomeAdapter(this)
    private var tab = Tab.FAVORITES

    /** Edit mode of the favourites: compact cards with handle, pencil and bin. */
    private var editing = false

    private val viewModel: HomeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val graph = appGraph
                HomeViewModel(graph.stops, graph.search, graph.location, graph.favorites)
            }
        }
    }

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result -> viewModel.onPermissionResult(result.values.any { it }) }

    /** Back from Nearby or Map goes to Favourites first. */
    private val backToFavorites = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            nav.selectedItemId = R.id.nav_favorites
        }
    }

    /** Back in edit mode leaves it (registered last, so it goes first). */
    private val leaveEditing = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setEditing(false)
    }

    /** Drag to reorder in edit mode: by the handle, or a long press on the card. */
    private val dragHelper = ItemTouchHelper(object : ItemTouchHelper.Callback() {
        override fun getMovementFlags(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder): Int {
            val draggable = editing && favoritesAdapter.editedFavoriteAt(holder.bindingAdapterPosition) != null &&
                viewModel.favorites.favorites.value.size > 1
            return if (draggable) makeMovementFlags(ItemTouchHelper.UP or ItemTouchHelper.DOWN, 0) else 0
        }

        override fun onMove(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            favoritesAdapter.moveRow(holder.bindingAdapterPosition, target.bindingAdapterPosition)

        override fun onSwiped(holder: RecyclerView.ViewHolder, direction: Int) = Unit

        override fun isLongPressDragEnabled() = editing

        override fun onSelectedChanged(holder: RecyclerView.ViewHolder?, actionState: Int) {
            super.onSelectedChanged(holder, actionState)
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG && holder != null) {
                favoritesAdapter.dragging = true
                favoritesAdapter.setDragged(holder, true)
            }
        }

        override fun clearView(recyclerView: RecyclerView, holder: RecyclerView.ViewHolder) {
            super.clearView(recyclerView, holder)
            favoritesAdapter.setDragged(holder, false)
            favoritesAdapter.dragging = false
            val position = holder.bindingAdapterPosition
            // Saved once, where it was dropped; then redrawn from the store (corners, actions).
            favoritesAdapter.editedFavoriteAt(position)?.let { fav ->
                viewModel.favorites.moveTo(fav.stop, favoritesAdapter.favoriteIndexAt(position))
            }
            last?.let { render(it.copy(favorites = viewModel.favorites.favorites.value)) }
        }
    })

    private enum class Tab { FAVORITES, NEARBY, MAP }

    override fun onStart() {
        super.onStart()
        // Favourites edited on the web or another phone show up here.
        appGraph.sync.syncIfStale()
        // Widgets catch up when the app is opened (only if their data is a few minutes old).
        FavoriteStopWidget.refreshOnAppOpen(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyInsets()

        binding.favoritesList.layoutManager = LinearLayoutManager(this)
        binding.favoritesList.adapter = favoritesAdapter
        binding.favoritesList.itemAnimator = null
        dragHelper.attachToRecyclerView(binding.favoritesList)
        binding.nearbyList.layoutManager = LinearLayoutManager(this)
        binding.nearbyList.adapter = nearbyAdapter
        binding.nearbyList.itemAnimator = null

        binding.searchBox.setOnClickListener { startActivity(SearchActivity.intent(this)) }
        binding.settingsButton.setOnClickListener { startActivity(SettingsActivity.intent(this)) }
        binding.favoritesRefresh.setOnRefreshListener { viewModel.refresh() }
        binding.nearbyRefresh.setOnRefreshListener {
            binding.nearbyRefresh.isRefreshing = false
            if (appGraph.location.hasPermission()) viewModel.loadNearby()
        }

        nav.menu.findItem(R.id.nav_map).isVisible = MapSupport.isAvailable(this)
        nav.setOnItemSelectedListener { item ->
            when (item.itemId) {
                R.id.nav_favorites -> show(Tab.FAVORITES)
                R.id.nav_nearby -> show(Tab.NEARBY)
                R.id.nav_map -> show(Tab.MAP)
            }
            true
        }
        nav.setOnItemReselectedListener { item ->
            when (item.itemId) {
                R.id.nav_favorites -> binding.favoritesList.smoothScrollToPosition(0)
                R.id.nav_nearby -> binding.nearbyList.smoothScrollToPosition(0)
            }
        }
        onBackPressedDispatcher.addCallback(this, backToFavorites)
        onBackPressedDispatcher.addCallback(this, leaveEditing)
        val restored = savedInstanceState?.getString(STATE_TAB)?.let { name -> Tab.entries.find { it.name == name } }
        val start = restored?.takeIf { it != Tab.MAP || MapSupport.isAvailable(this) } ?: Tab.FAVORITES
        nav.selectedItemId = when (start) {
            Tab.FAVORITES -> R.id.nav_favorites
            Tab.NEARBY -> R.id.nav_nearby
            Tab.MAP -> R.id.nav_map
        }
        show(start)
        if (start == Tab.FAVORITES && savedInstanceState?.getBoolean(STATE_EDITING) == true) setEditing(true)

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    combine(
                        viewModel.favorites.favorites,
                        viewModel.boards,
                        viewModel.nearby,
                        appGraph.lines.palette,
                        appGraph.recents.items,
                    ) { favs, boards, nearby, palette, recents -> Snapshot(favs, boards, nearby, palette, recents) }
                        .collect { snapshot ->
                            viewModel.loadMissing(snapshot.favorites)
                            render(snapshot)
                        }
                }
                launch { viewModel.refreshing.collect { binding.favoritesRefresh.isRefreshing = it } }
                launch { appGraph.lines.ensureLoaded() }
                launch { viewModel.pollWhileVisible() }
                launch {
                    // Minutes left move without network.
                    while (true) {
                        delay(TICK_MS)
                        last?.let(::render)
                    }
                }
                if (tab == Tab.NEARBY) viewModel.onNearbyShown()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_TAB, tab.name)
        outState.putBoolean(STATE_EDITING, editing)
    }

    private fun show(target: Tab) {
        if (target != Tab.FAVORITES) setEditing(false)
        tab = target
        binding.favoritesRefresh.isVisible = target == Tab.FAVORITES
        binding.nearbyRefresh.isVisible = target == Tab.NEARBY
        binding.mapPanel.isVisible = target == Tab.MAP
        // The map has its own header and controls.
        binding.headerBand.isVisible = target != Tab.MAP
        ViewCompat.requestApplyInsets(binding.root)
        // Light icons over the band; over the map tab's surface, the theme's.
        val night = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        WindowCompat.getInsetsController(window, binding.root).isAppearanceLightStatusBars =
            target == Tab.MAP && !night
        backToFavorites.isEnabled = target != Tab.FAVORITES
        if (target == Tab.NEARBY) viewModel.onNearbyShown()
        if (target == Tab.MAP && supportFragmentManager.findFragmentByTag(MAP_TAG) == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.mapPanel, MapFragment.newInstance(MapActivity.nearbyArgs(), MapFragment.Host.TAB), MAP_TAG)
                .commit()
        }
    }

    /**
     * Edge to edge: the header band runs under the status bar (and under side
     * cutouts); when it's hidden (map tab) the content clears the status bar.
     * The bottom bar handles its own inset, while on tablets (rail on the side)
     * the content takes it.
     */
    private fun applyInsets() {
        val rail = nav is NavigationRailView
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            val band = binding.headerBand.isVisible
            binding.headerBand.updatePadding(left = bars.left, top = bars.top, right = bars.right)
            binding.content.updatePadding(
                left = bars.left,
                top = if (band) 0 else bars.top,
                right = bars.right,
                bottom = if (rail) bars.bottom else 0,
            )
            insets
        }
    }

    private data class Snapshot(
        val favorites: List<Favorite>,
        val boards: Map<String, FavoriteBoard>,
        val nearby: NearbyState,
        val palette: LinePalette,
        val recents: List<Recent>,
    )

    private var last: Snapshot? = null

    private fun render(s: Snapshot) {
        last = s
        val now = Instant.now()
        val offline = s.favorites.any { s.boards[it.stopId]?.problem == ApiResult.Offline } ||
            (s.nearby as? NearbyState.Problem)?.failure == ApiResult.Offline
        listOf(favoritesAdapter, nearbyAdapter).forEach {
            it.palette = s.palette
            it.now = now
        }
        favoritesAdapter.submit(favoriteRows(s, offline))
        nearbyAdapter.submit(nearbyRows(s.nearby, offline))
    }

    private fun favoriteRows(s: Snapshot, offline: Boolean): List<Row> = buildList {
        // Nothing left to edit (the last one removed here, or by a sync).
        if (s.favorites.isEmpty() && editing) setEditing(false, redraw = false)
        if (offline && !editing) add(Row.Banner(getString(R.string.problem_offline_short)))
        if (s.favorites.isEmpty()) {
            add(
                Row.Empty(
                    R.drawable.ic_star,
                    getString(R.string.favorites_empty_title),
                    getString(R.string.favorites_empty),
                    getString(R.string.favorites_empty_action),
                    MessageAction.SEARCH,
                ),
            )
            if (s.recents.isNotEmpty()) {
                add(Row.Title(getString(R.string.recents_title)))
                s.recents.forEachIndexed { i, r -> add(Row.RecentItem(r, i == 0, i == s.recents.lastIndex)) }
            }
        } else {
            add(Row.EditBar(editing))
            s.favorites.forEachIndexed { i, fav ->
                val board = s.boards[fav.stopId]
                val first = i == 0
                val last = i == s.favorites.lastIndex
                add(
                    if (editing) {
                        Row.FavEdit(fav, board, first, last, i, s.favorites.size)
                    } else {
                        Row.Fav(fav, board, first, last, i, s.favorites.size)
                    },
                )
            }
        }
    }

    private fun nearbyRows(nearby: NearbyState, offline: Boolean): List<Row> = buildList {
        val title = getString(R.string.nearby_title)
        val icon = R.drawable.ic_near_me
        val useLocation = getString(R.string.nearby_use_location)
        val retry = getString(R.string.retry)
        when (nearby) {
            NearbyState.NeedsPermission ->
                add(Row.Empty(icon, title, getString(R.string.nearby_permission), useLocation, MessageAction.USE_LOCATION))
            NearbyState.Denied ->
                add(Row.Empty(icon, title, getString(R.string.nearby_denied), useLocation, MessageAction.USE_LOCATION))
            NearbyState.Disabled ->
                add(Row.Empty(icon, title, getString(R.string.nearby_disabled), retry, MessageAction.RETRY_NEARBY))
            NearbyState.Locating ->
                add(Row.Empty(R.drawable.ic_my_location, null, getString(R.string.nearby_locating)))
            NearbyState.NoLocation ->
                add(Row.Empty(icon, title, getString(R.string.nearby_no_location), retry, MessageAction.RETRY_NEARBY))
            is NearbyState.Problem -> {
                if (offline) add(Row.Banner(getString(R.string.problem_offline_short)))
                add(Row.Empty(R.drawable.ic_cloud_off, null, Display.problemShort(this@MainActivity, nearby.failure), retry, MessageAction.RETRY_NEARBY))
            }
            is NearbyState.Ready -> if (nearby.stops.isEmpty()) {
                add(Row.Empty(icon, null, getString(R.string.nearby_empty), getString(R.string.refresh_nearby), MessageAction.RETRY_NEARBY))
            } else {
                nearby.stops.forEachIndexed { i, stop ->
                    add(Row.Nearby(stop, i == 0, i == nearby.stops.lastIndex))
                }
            }
        }
    }

    override fun openStop(stop: StopRef, name: String) {
        startActivity(StopActivity.intent(this, stop, name))
    }

    override fun editFavorite(favorite: Favorite) {
        val lines = viewModel.boards.value[favorite.stopId]?.board?.arrivals.orEmpty().map { it.line }
        FavoriteEditSheet.show(this, viewModel.favorites, favorite, lines, ::removeFavorite)
    }

    override fun removeFavorite(favorite: Favorite) {
        val before = viewModel.favorites.favorites.value
        viewModel.favorites.remove(favorite.stop)
        Snackbar.make(binding.root, R.string.favorite_removed, Snackbar.LENGTH_LONG)
            .apply { if (nav !is NavigationRailView) setAnchorView(nav) }
            .setAction(R.string.undo) { viewModel.favorites.replaceAll(before) }
            .show()
    }

    override fun setEditing(editing: Boolean) = setEditing(editing, redraw = true)

    private fun setEditing(on: Boolean, redraw: Boolean) {
        val target = on && tab == Tab.FAVORITES
        if (target == editing) return
        editing = target
        viewModel.setEditing(target)
        leaveEditing.isEnabled = target
        binding.favoritesRefresh.isEnabled = !target
        // Cards slide into place while reordering; outside edit mode the list just redraws.
        binding.favoritesList.itemAnimator = if (target) DefaultItemAnimator() else null
        if (redraw) last?.let(::render)
    }

    override fun startDrag(holder: RecyclerView.ViewHolder) = dragHelper.startDrag(holder)

    override fun openRecent(recent: Recent) {
        val stop = recent.stop
        if (stop != null) {
            startActivity(StopActivity.intent(this, stop, recent.name))
        } else {
            startActivity(LineActivity.intent(this, recent.networkOrUnknown, recent.label.orEmpty(), recent.routeId, recent.name))
        }
    }

    override fun moveFavorite(favorite: Favorite, delta: Int) = viewModel.favorites.move(favorite.stop, delta)

    override fun messageAction(action: MessageAction) {
        when (action) {
            MessageAction.USE_LOCATION ->
                if (appGraph.location.hasPermission()) viewModel.loadNearby() else locationPermission.launch(LocationSource.PERMISSIONS)
            MessageAction.RETRY_NEARBY -> viewModel.loadNearby()
            MessageAction.SEARCH -> startActivity(SearchActivity.intent(this))
        }
    }

    private companion object {
        const val TICK_MS = 15_000L
        const val STATE_TAB = "tab"
        const val STATE_EDITING = "editing"
        const val MAP_TAG = "map"
    }
}
