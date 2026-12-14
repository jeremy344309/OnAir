package com.israeliradio.app.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.abs

/**
 * Rough outlines of the world's countries (assets/geo/countries.json, from Natural Earth via
 * datasets/geo-countries, simplified, with a ~25 km margin so coastal and border stations count).
 *
 * The station directory's map positions are typed in by whoever added the station, and a few
 * percent are wrong: an Israeli station in Antarctica, a German one in the Atlantic, latitude and
 * longitude swapped. [place] checks each station against the country it lists and corrects it.
 */
class CountryShapes(private val countries: Map<String, Country>) {

    class Country(val centerLat: Double, val centerLon: Double, val rings: List<DoubleArray>)

    /** How a station's position was judged. */
    enum class Fix { OK, SWAPPED, SIGN, MOVED_TO_COUNTRY, UNKNOWN_COUNTRY }

    fun contains(countryCode: String, lat: Double, lon: Double): Boolean =
        (listOf(countryCode) + ALIASES[countryCode].orEmpty()).any { cc ->
            countries[cc]?.rings?.any { inRing(lat, lon, it) } == true
        }

    /**
     * The position to show for a station: its own if it's inside the country it lists; else the
     * same numbers swapped or with a sign flipped, if that lands inside; else a spot near the
     * middle of its country (spread a little so such stations don't sit exactly on top of each other).
     */
    fun place(countryCode: String?, lat: Double, lon: Double, id: String): Triple<Double, Double, Fix> {
        val cc = countryCode?.uppercase()
        if (cc == null || (cc !in countries && ALIASES[cc].orEmpty().none { it in countries })) return Triple(lat, lon, Fix.UNKNOWN_COUNTRY)
        if (contains(cc, lat, lon)) return Triple(lat, lon, Fix.OK)
        if (abs(lon) <= 90 && contains(cc, lon, lat)) return Triple(lon, lat, Fix.SWAPPED)
        for ((a, b) in listOf(-lat to lon, lat to -lon, -lat to -lon)) {
            if (contains(cc, a, b)) return Triple(a, b, Fix.SIGN)
        }
        val home = countries[cc] ?: ALIASES[cc].orEmpty().firstNotNullOf { countries[it] }
        val h = id.hashCode()
        return Triple(home.centerLat + ((h and 0xFF) - 128) / 2500.0, home.centerLon + (((h shr 8) and 0xFF) - 128) / 2500.0, Fix.MOVED_TO_COUNTRY)
    }

    companion object {
        /** Codes that are often used for a neighbour (US Minor Islands for the US; Israel/Palestine). */
        private val ALIASES = mapOf("UM" to listOf("US"), "IL" to listOf("PS"), "PS" to listOf("IL"))

        /** Ray casting; ring points are lon,lat pairs. */
        private fun inRing(lat: Double, lon: Double, ring: DoubleArray): Boolean {
            var inside = false
            val n = ring.size / 2
            var j = n - 1
            for (i in 0 until n) {
                val xi = ring[2 * i]; val yi = ring[2 * i + 1]
                val xj = ring[2 * j]; val yj = ring[2 * j + 1]
                if ((yi > lat) != (yj > lat) && lon < (xj - xi) * (lat - yi) / (yj - yi) + xi) inside = !inside
                j = i
            }
            return inside
        }

        /** {"IL":{"c":[lat,lon],"p":[[[lon,lat],...],...]}, ...} */
        fun parse(text: String): CountryShapes {
            val root = Json.parseToJsonElement(text) as JsonObject
            return CountryShapes(root.mapValues { (_, v) ->
                val o = v as JsonObject
                val c = o["c"] as JsonArray
                val rings = (o["p"] as JsonArray).map { ring ->
                    val pts = ring as JsonArray
                    DoubleArray(pts.size * 2).also { arr ->
                        pts.forEachIndexed { i, pt ->
                            val xy = pt as JsonArray
                            arr[2 * i] = xy[0].jsonPrimitive.double; arr[2 * i + 1] = xy[1].jsonPrimitive.double
                        }
                    }
                }
                Country(c[0].jsonPrimitive.double, c[1].jsonPrimitive.double, rings)
            })
        }
    }
}
