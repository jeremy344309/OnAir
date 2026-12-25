package com.israeliradio.app.playback

import com.israeliradio.app.data.Positions

/** Decides which apps may ask the player about your own files and recordings. Pure, so it can be tested. */
object OwnFiles {
    /** Android Auto, a car's own media app and the car's assistant. */
    val CAR = setOf("com.google.android.projection.gearhead", "com.android.car.media", "com.google.android.carassistant")

    /**
     * @param app the app that asks, @param own this app
     * @param trusted Android lets it control every player (system parts, media buttons, an app with access to notifications)
     * @param companion the player's own connections for the notification and the car
     */
    fun mayKnow(app: String, own: String, trusted: Boolean, companion: Boolean): Boolean = app == own || trusted || companion || app in CAR

    /** An id that is, or leads to, something of yours. */
    fun isPrivate(id: String): Boolean = Positions.isOwn(id) || id == MediaIds.MY_FILES || id.startsWith(MediaIds.FILE_FOLDER_PREFIX)
}
