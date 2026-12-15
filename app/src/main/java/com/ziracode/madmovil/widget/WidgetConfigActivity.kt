package com.ziracode.madmovil.widget

import androidx.activity.enableEdgeToEdge
import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.ziracode.madmovil.R
import com.ziracode.madmovil.appGraph
import com.ziracode.madmovil.databinding.ActivityWidgetConfigBinding
import com.ziracode.madmovil.databinding.ItemWidgetStopBinding
import com.ziracode.madmovil.ui.common.CardGroups
import com.ziracode.madmovil.ui.common.Display

/**
 * Shown by the launcher when the widget is placed: pick the favourite stop
 * it shows. Leaving without choosing cancels the widget (the launcher drops it).
 */
class WidgetConfigActivity : AppCompatActivity() {

    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(Activity.RESULT_CANCELED, result())
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }

        val binding = ActivityWidgetConfigBinding.inflate(layoutInflater)
        setContentView(binding.root)

        val favorites = appGraph.favorites.favorites.value
        if (favorites.isEmpty()) binding.hint.setText(R.string.widget_config_empty)
        favorites.forEachIndexed { index, favorite ->
            val row = ItemWidgetStopBinding.inflate(layoutInflater, binding.list, false)
            CardGroups.shape(row.card, index == 0, index == favorites.lastIndex)
            row.title.text = favorite.title
            row.subtitle.text = getString(R.string.stop_result_subtitle, Display.stopFamily(this, favorite.stop), favorite.stop.code)
            row.card.setOnClickListener {
                WidgetStore(this).put(widgetId, WidgetStore.Config(favorite.stopId, favorite.title))
                FavoriteStopWidget.refreshNow(this, widgetId)
                setResult(Activity.RESULT_OK, result())
                finish()
            }
            binding.list.addView(row.root)
        }
    }

    private fun result() = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
}
