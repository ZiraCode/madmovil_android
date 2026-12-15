package com.ziracode.madmovil.ui.map

import android.app.ActivityManager
import android.content.Context

/** Whether this device can draw the map at all. */
object MapSupport {

    /**
     * MapLibre's OpenGL renderer needs OpenGL ES 3.0. Practically every phone
     * since 2013 has it, but minSdk 24 does not guarantee it: without it the
     * map buttons stay hidden instead of the app crashing in the renderer.
     */
    fun isAvailable(context: Context): Boolean {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
        return am.deviceConfigurationInfo.reqGlEsVersion >= GLES_30
    }

    private const val GLES_30 = 0x30000
}
