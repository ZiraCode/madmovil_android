package com.ziracode.madmovil

import android.app.Application
import com.ziracode.madmovil.data.AlertStore
import com.ziracode.madmovil.data.DeviceIdStore
import com.ziracode.madmovil.data.FareCatalog
import com.ziracode.madmovil.data.FavoritesStore
import com.ziracode.madmovil.data.LocationSource
import com.ziracode.madmovil.data.RecentsStore
import com.ziracode.madmovil.data.SearchRepository
import com.ziracode.madmovil.data.LineCatalog
import com.ziracode.madmovil.data.LinesRepository
import com.ziracode.madmovil.data.StopsRepository
import com.ziracode.madmovil.data.SyncEngine
import com.ziracode.madmovil.data.SyncPrefs
import com.ziracode.madmovil.data.ThemeStore
import com.ziracode.madmovil.data.VaultClient
import com.ziracode.madmovil.data.api.ApiClient
import com.ziracode.madmovil.data.api.IdentityInterceptor
import com.ziracode.madmovil.data.api.RateLimitGate
import com.ziracode.madmovil.widget.StopShortcuts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.SupervisorJob
import okhttp3.Cache
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit

/** Application with the manual dependency graph (no DI framework). */
class MadMovilApp : Application() {

    lateinit var graph: AppGraph
        private set

    override fun onCreate() {
        super.onCreate()
        graph = AppGraph(this)
        // Light/dark/system from Settings, before the first activity is created.
        graph.theme.apply()
        // The engine listens to favourite changes from any screen.
        graph.sync
        // Launcher shortcuts follow the favourites, wherever they change (here or by sync).
        MainScope().launch {
            graph.favorites.favorites.collect { StopShortcuts.sync(this@MadMovilApp, it) }
        }
    }
}

/** Singletons shared by every screen. Created once, lazily. */
class AppGraph(app: Application) {

    private val deviceIdStore = DeviceIdStore(app)

    private val http: OkHttpClient by lazy {
        OkHttpClient.Builder()
            // Honours the server's Cache-Control (arrivals are no-store).
            .cache(Cache(File(app.cacheDir, "http"), HTTP_CACHE_BYTES))
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .addInterceptor(IdentityInterceptor(USER_AGENT, deviceIdStore::current))
            .build()
    }

    val api: ApiClient by lazy { ApiClient(http, API_BASE_URL.toHttpUrl(), RateLimitGate()) }

    /**
     * Map styles, glyphs, sprites and PMTiles ranges (tiles.madmovil.es).
     * Its own client: the daily X-Device-Id only goes to the API, never here.
     * MapLibre keeps its own cache of styles, glyphs and sprites.
     */
    val tilesHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("User-Agent", USER_AGENT).build())
            }
            .build()
    }

    val stops: StopsRepository by lazy { StopsRepository(api) }

    val search: SearchRepository by lazy { SearchRepository(api) }

    val linesRepository: LinesRepository by lazy { LinesRepository(api) }

    val favorites: FavoritesStore by lazy { FavoritesStore(app) }

    val location: LocationSource by lazy { LocationSource(app) }

    /** Light, dark or system theme (Settings). */
    val theme: ThemeStore by lazy { ThemeStore(app) }

    /** Last stops and lines opened (search screen), on the phone only. */
    val recents: RecentsStore by lazy { RecentsStore(app) }

    /** Arrival alerts in progress (M6): shared by the stop screen and the alert service. */
    val alerts: AlertStore by lazy { AlertStore(app) }

    /** App-wide scope for work that outlives a screen (favourites sync). */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val sync: SyncEngine by lazy { SyncEngine(favorites, VaultClient(api), SyncPrefs(app), appScope) }

    /** Line colours and names; on disk in noBackupFilesDir (re-downloadable, not user data). */
    val lines: LineCatalog by lazy { LineCatalog(api, File(app.noBackupFilesDir, "line-catalog.json")) }

    /** Ticket prices; on disk next to the line catalogue (re-downloadable, not user data). */
    val fares: FareCatalog by lazy { FareCatalog(api, File(app.noBackupFilesDir, "fares.json")) }

    companion object {
        /** The only API host (the workers.dev hostname answers 404 on purpose). */
        const val API_BASE_URL = "https://api.madmovil.es/"
        val USER_AGENT = "MadMovil-Android/${BuildConfig.VERSION_NAME}"
        private const val HTTP_CACHE_BYTES = 20L * 1024 * 1024
    }
}

val android.content.Context.appGraph: AppGraph
    get() = (applicationContext as MadMovilApp).graph
