package np.org.nepaltiptotoe.data.offline

import np.org.nepaltiptotoe.data.model.CartoMapStyle
import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates 100% Offline MapLibre GL Style v8 JSON documents wired exclusively to `http://127.0.0.1:<port>`.
 *
 * Zero external CDN URLs, zero Google servers, zero remote glyph/sprite fetches.
 * Supports 4 high-contrast outdoor cartographic styles, DEM hillshade, >30°/>45° slope overlay,
 * 10-layer color-coded GIS domains (L01..L10), and dual-epoch comparison opacity.
 */
object MapLibreStyleBuilder {

    fun buildStyleJson(
        baseUrl: String,
        style: CartoMapStyle,
        showAdminLayer: Boolean,
        showContours: Boolean,
        showHillshade: Boolean,
        showSlopeHazard: Boolean,
        hasBaseVectorPack: Boolean,
        hasContourPack: Boolean,
        hasDemPack: Boolean,
        hasSlopePack: Boolean,
        compareEpochOpacity: Float
    ): String {
        val bgHex = when (style) {
            CartoMapStyle.TOPO_DAY -> "#0E1A24"
            CartoMapStyle.SNOW_GLARE -> "#F8FAFC"
            CartoMapStyle.NIGHT_LOW_LIGHT -> "#080B12"
            CartoMapStyle.HAZARD_FOCUS -> "#11161F"
        }
        val nepalFillHex = when (style) {
            CartoMapStyle.TOPO_DAY -> "#172A3A"
            CartoMapStyle.SNOW_GLARE -> "#E2E8F0"
            CartoMapStyle.NIGHT_LOW_LIGHT -> "#15121A"
            CartoMapStyle.HAZARD_FOCUS -> "#1B2230"
        }
        val borderHex = when (style) {
            CartoMapStyle.TOPO_DAY -> "#38BDF8"
            CartoMapStyle.SNOW_GLARE -> "#0F172A"
            CartoMapStyle.NIGHT_LOW_LIGHT -> "#DC2626"
            CartoMapStyle.HAZARD_FOCUS -> "#64748B"
        }
        val corridorHex = when (style) {
            CartoMapStyle.SNOW_GLARE -> "#B45309"
            CartoMapStyle.NIGHT_LOW_LIGHT -> "#F59E0B"
            CartoMapStyle.HAZARD_FOCUS -> "#F59E0B"
            else -> "#38BDF8"
        }
        val routeHex = when (style) {
            CartoMapStyle.SNOW_GLARE -> "#047857"
            CartoMapStyle.NIGHT_LOW_LIGHT -> "#F97316"
            else -> "#10B981"
        }

        val sources = JSONObject()
        // 1. Offline WGS84 Graticule & Scale Raster Tiles (always available on 127.0.0.1)
        sources.put(
            "graticule",
            JSONObject().apply {
                put("type", "raster")
                put("tiles", JSONArray().put("$baseUrl/tiles/graticule/${style.id}/{z}/{x}/{y}.png"))
                put("tileSize", 256)
                put("minzoom", 4)
                put("maxzoom", 15)
            }
        )

        // 2. Optional sideloaded OSM Vector Base Tiles (.pmtiles)
        if (hasBaseVectorPack) {
            sources.put(
                "osm_base",
                JSONObject().apply {
                    put("type", "vector")
                    put("tiles", JSONArray().put("$baseUrl/tiles/base/{z}/{x}/{y}.pbf"))
                    put("minzoom", 0)
                    put("maxzoom", 15)
                }
            )
        }

        // 3. Optional sideloaded Terrarium DEM (.mbtiles) for hardware Hillshade
        if (hasDemPack && showHillshade) {
            sources.put(
                "nepal_dem",
                JSONObject().apply {
                    put("type", "raster-dem")
                    put("tiles", JSONArray().put("$baseUrl/tiles/dem/{z}/{x}/{y}.png"))
                    put("tileSize", 256)
                    put("encoding", "terrarium")
                    put("minzoom", 5)
                    put("maxzoom", 12)
                }
            )
        }

        // 4. Optional sideloaded Slope Hazard (>30° / >45°) Raster Tiles (.mbtiles)
        if (hasSlopePack && showSlopeHazard) {
            sources.put(
                "nepal_slope",
                JSONObject().apply {
                    put("type", "raster")
                    put("tiles", JSONArray().put("$baseUrl/tiles/slope/{z}/{x}/{y}.png"))
                    put("tileSize", 256)
                    put("minzoom", 5)
                    put("maxzoom", 12)
                }
            )
        }

        // 5. Optional sideloaded 10m/20m/50m Contours (.pmtiles)
        if (hasContourPack && showContours) {
            sources.put(
                "nepal_contours",
                JSONObject().apply {
                    put("type", "vector")
                    put("tiles", JSONArray().put("$baseUrl/tiles/contours/{z}/{x}/{y}.pbf"))
                    put("minzoom", 9)
                    put("maxzoom", 15)
                }
            )
        }

        // 6. Bundled Official Survey Dept Nepal + 7 Provinces Polygons
        sources.put(
            "nepal_admin",
            JSONObject().apply {
                put("type", "geojson")
                put("data", "$baseUrl/geo/admin.geojson")
            }
        )

        // 7. Dynamic Filtered 10-Layer 4D Nepal Features
        sources.put(
            "nepal_features",
            JSONObject().apply {
                put("type", "geojson")
                put("data", "$baseUrl/geo/features.geojson")
            }
        )

        // 8. Active Offline Route & Live GNSS Recorded Track
        sources.put(
            "active_route",
            JSONObject().apply {
                put("type", "geojson")
                put("data", "$baseUrl/geo/route.geojson")
            }
        )
        sources.put(
            "live_track",
            JSONObject().apply {
                put("type", "geojson")
                put("data", "$baseUrl/geo/track.geojson")
            }
        )

        val layers = JSONArray()
        layers.put(
            JSONObject().apply {
                put("id", "bg")
                put("type", "background")
                put("paint", JSONObject().put("background-color", bgHex))
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "graticule-raster")
                put("type", "raster")
                put("source", "graticule")
                put("paint", JSONObject().put("raster-opacity", 0.92))
            }
        )

        // Official Nepal & 7 Provinces Admin Fill & Borders
        if (showAdminLayer) {
            layers.put(
                JSONObject().apply {
                    put("id", "nepal-admin-fill")
                    put("type", "fill")
                    put("source", "nepal_admin")
                    put("paint", JSONObject().apply {
                        put("fill-color", nepalFillHex)
                        put("fill-opacity", 0.52)
                    })
                }
            )
            layers.put(
                JSONObject().apply {
                    put("id", "nepal-admin-line")
                    put("type", "line")
                    put("source", "nepal_admin")
                    put("paint", JSONObject().apply {
                        put("line-color", borderHex)
                        put("line-width", JSONArray().put("case").put(JSONArray().put("==").put(JSONArray().put("get").put("admin_level")).put(0)).put(2.6).put(1.25))
                        put("line-opacity", 0.85)
                    })
                }
            )
        }

        if (hasBaseVectorPack) {
            layers.put(
                JSONObject().apply {
                    put("id", "osm-water")
                    put("type", "line")
                    put("source", "osm_base")
                    put("source-layer", "waterway")
                    put("paint", JSONObject().put("line-color", "#0EA5E9").put("line-width", 1.2))
                }
            )
            layers.put(
                JSONObject().apply {
                    put("id", "osm-roads")
                    put("type", "line")
                    put("source", "osm_base")
                    put("source-layer", "transportation")
                    put("paint", JSONObject().put("line-color", if (style == CartoMapStyle.SNOW_GLARE) "#334155" else "#94A3B8").put("line-width", 1.4))
                }
            )
        }

        if (hasDemPack && showHillshade) {
            layers.put(
                JSONObject().apply {
                    put("id", "nepal-hillshade")
                    put("type", "hillshade")
                    put("source", "nepal_dem")
                    put("paint", JSONObject().apply {
                        put("hillshade-exaggeration", 0.55)
                        put("hillshade-shadow-color", if (style == CartoMapStyle.NIGHT_LOW_LIGHT) "#000000" else "#0F172A")
                    })
                }
            )
        }

        if (hasSlopePack && showSlopeHazard) {
            layers.put(
                JSONObject().apply {
                    put("id", "nepal-slope-hazard")
                    put("type", "raster")
                    put("source", "nepal_slope")
                    put("paint", JSONObject().put("raster-opacity", if (style == CartoMapStyle.HAZARD_FOCUS) 0.85 else 0.55))
                }
            )
        }

        if (hasContourPack && showContours) {
            layers.put(
                JSONObject().apply {
                    put("id", "nepal-contours-50")
                    put("type", "line")
                    put("source", "nepal_contours")
                    put("source-layer", "contours_50m")
                    put("paint", JSONObject().put("line-color", "#94A3B8").put("line-width", 0.7).put("line-opacity", 0.55))
                }
            )
        }

        // Gandaki & Trans-Himalayan Corridor LineStrings
        layers.put(
            JSONObject().apply {
                put("id", "nepal-corridor-lines")
                put("type", "line")
                put("source", "nepal_features")
                put("filter", JSONArray().put("==").put(JSONArray().put("geometry-type")).put("LineString"))
                put("paint", JSONObject().apply {
                    put("line-color", corridorHex)
                    put("line-width", 3.6)
                    put("line-opacity", 0.92)
                })
            }
        )

        // Active Offline Route Polyline
        layers.put(
            JSONObject().apply {
                put("id", "active-route-glow")
                put("type", "line")
                put("source", "active_route")
                put("paint", JSONObject().apply {
                    put("line-color", routeHex)
                    put("line-width", 8.0)
                    put("line-opacity", 0.30)
                })
            }
        )
        layers.put(
            JSONObject().apply {
                put("id", "active-route-line")
                put("type", "line")
                put("source", "active_route")
                put("paint", JSONObject().apply {
                    put("line-color", routeHex)
                    put("line-width", 4.0)
                    put("line-opacity", 0.98)
                })
            }
        )

        // Live Recorded GNSS Track
        layers.put(
            JSONObject().apply {
                put("id", "live-track-line")
                put("type", "line")
                put("source", "live_track")
                put("paint", JSONObject().apply {
                    put("line-color", "#EC4899")
                    put("line-width", 3.5)
                })
            }
        )

        // 10-Layer Color-Coded Point Features (Interactive Tappable Layer)
        val colorExpr = JSONArray().apply {
            put("match")
            put(JSONArray().put("get").put("layer_code"))
            put("L01"); put("#38BDF8")
            put("L02"); put("#A78BFA")
            put("L03"); put("#0EA5E9")
            put("L04"); put("#F59E0B")
            put("L05"); put("#10B981")
            put("L06"); put("#D97706")
            put("L07"); put("#EF4444")
            put("L08"); put("#06B6D4")
            put("L09"); put("#22C55E")
            put("L10"); put("#F97316")
            put("#E2E8F0")
        }

        val radiusExpr = JSONArray().apply {
            put("case")
            put(JSONArray().put("==").put(JSONArray().put("get").put("is_sprint1")).put(true)); put(8.5)
            put(JSONArray().put("==").put(JSONArray().put("get").put("layer_code")).put("L07")); put(if (style == CartoMapStyle.HAZARD_FOCUS) 9.5 else 6.5)
            put(JSONArray().put("==").put(JSONArray().put("get").put("layer_code")).put("L05")); put(5.5)
            put(4.2)
        }

        val opacityExpr = JSONArray().apply {
            put("case")
            put(JSONArray().put("==").put(JSONArray().put("get").put("is_compare_only")).put(true))
            put(compareEpochOpacity.toDouble().coerceIn(0.15, 1.0))
            put(0.95)
        }

        // Pulsing Hazard Halo for GLOF Lakes
        layers.put(
            JSONObject().apply {
                put("id", "glof-hazard-halo")
                put("type", "circle")
                put("source", "nepal_features")
                put("filter", JSONArray().put("==").put(JSONArray().put("get").put("category")).put("GLOF_LAKE"))
                put("paint", JSONObject().apply {
                    put("circle-radius", if (style == CartoMapStyle.HAZARD_FOCUS) 18.0 else 14.0)
                    put("circle-color", "#EF4444")
                    put("circle-opacity", 0.28)
                    put("circle-stroke-width", 1.5)
                    put("circle-stroke-color", "#FCA5A5")
                })
            }
        )

        layers.put(
            JSONObject().apply {
                put("id", "nepal-feature-points")
                put("type", "circle")
                put("source", "nepal_features")
                put("filter", JSONArray().put("==").put(JSONArray().put("geometry-type")).put("Point"))
                put("paint", JSONObject().apply {
                    put("circle-radius", radiusExpr)
                    put("circle-color", colorExpr)
                    put("circle-opacity", opacityExpr)
                    put("circle-stroke-width", 1.6)
                    put("circle-stroke-color", if (style == CartoMapStyle.SNOW_GLARE) "#0F172A" else "#FFFFFF")
                })
            }
        )

        return JSONObject().apply {
            put("version", 8)
            put("name", "NepalTipToToe-${style.id}")
            put("sources", sources)
            put("layers", layers)
        }.toString()
    }
}
