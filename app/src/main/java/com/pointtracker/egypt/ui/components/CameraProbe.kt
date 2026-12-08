package com.pointtracker.egypt.ui.components

/**
 * The camera the map is actually showing, published for the on-device checks.
 *
 * The checks used to read the camera out of the semantics tree, which lagged behind the drawing:
 * the map moved, the readout did not, and a working map looked broken. This is written after every
 * composition that changed the camera, so a check reads the same value the map is drawing with.
 */
object CameraProbe {
    @Volatile
    var camera: MapCamera? = null

    /** How many times the screen has been asked to move the camera since the counter was reset. */
    @Volatile
    var moves: Int = 0
}
