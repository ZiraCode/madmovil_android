package com.ziracode.madmovil.ui.map

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.ziracode.madmovil.R
import com.ziracode.madmovil.domain.Network
import com.ziracode.madmovil.domain.StopRef
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_DIRECTION
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_LABEL
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_MODE
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_NETWORK
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_ROUTE_ID
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_STOP_ID
import com.ziracode.madmovil.ui.map.MapFragment.Companion.EXTRA_STOP_NAME

/** Full-screen map: the route of a line or the vehicles of a stop ([MapFragment]). */
class MapActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_map)
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.mapHost, MapFragment.newInstance(intent.extras ?: Bundle(), MapFragment.Host.SCREEN))
                .commit()
        }
    }

    companion object {
        fun routeIntent(context: Context, network: Network, label: String, routeId: String?, direction: Int): Intent =
            Intent(context, MapActivity::class.java)
                .putExtra(EXTRA_MODE, "route")
                .putExtra(EXTRA_NETWORK, network.name)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_ROUTE_ID, routeId)
                .putExtra(EXTRA_DIRECTION, direction)

        fun stopIntent(context: Context, stop: StopRef, name: String?): Intent =
            Intent(context, MapActivity::class.java)
                .putExtra(EXTRA_MODE, "stop")
                .putExtra(EXTRA_STOP_ID, stop.favoriteId)
                .putExtra(EXTRA_STOP_NAME, name)

        /** Arguments of the home screen's Map tab: stops in an area. */
        fun nearbyArgs(): Bundle = Bundle().apply { putString(EXTRA_MODE, "nearby") }
    }
}
