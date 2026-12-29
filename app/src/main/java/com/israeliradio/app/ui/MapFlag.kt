package com.israeliradio.app.ui



/** A country on the map with the number of its TV channels. */
data class MapFlag(val country: String, val name: String, val lon: Double, val lat: Double, val count: Int)
