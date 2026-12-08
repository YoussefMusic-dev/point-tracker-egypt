package com.pointtracker.egypt.location

/**
 * Lets an on-device test say which way the phone is facing. The emulator console refuses to supply
 * a heading, and the map's heading arrow has to be checked turned, not only pointing straight up.
 * Nothing in the app writes this; it stays null in normal use.
 */
object LocationProbe {
    @Volatile
    var bearingDegOverride: Float? = null
}
