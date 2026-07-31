package com.hayesbh.averyscoloringbook.data

import android.content.res.AssetManager
import android.graphics.Color
import com.hayesbh.averyscoloringbook.model.DrawingCatalog
import com.hayesbh.averyscoloringbook.model.DrawingCatalogEntry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import com.hayesbh.averyscoloringbook.model.RasterLineArt
import com.hayesbh.averyscoloringbook.model.withColorableBackground
import org.json.JSONObject

class AssetCatalogRepository(
    private val assets: AssetManager,
) {
    @Volatile
    private var loadedCatalog: DrawingCatalog? = null
    private val definitionCache =
        BoundedLruCache<String, DrawingDefinition>(DEFINITION_CACHE_SIZE)

    fun load(): DrawingCatalog {
        loadedCatalog?.let { return it }
        return synchronized(this) {
            loadedCatalog ?: loadCatalogIndex().also { loadedCatalog = it }
        }
    }

    fun loadDrawing(drawingId: String): DrawingDefinition {
        definitionCache[drawingId]?.let { return it }
        val entry = load().entry(drawingId)
            ?: error("Drawing $drawingId is not in the catalog")
        val drawing = parseDrawing(entry)
        require(drawing.id == drawingId) {
            "Drawing definition id ${drawing.id} does not match $drawingId"
        }
        definitionCache.put(drawingId, drawing)
        return drawing
    }

    fun cachedDrawing(drawingId: String): DrawingDefinition? =
        definitionCache[drawingId]

    internal fun cachedDefinitionCount(): Int =
        definitionCache.size()

    private fun loadCatalogIndex(): DrawingCatalog {
        val catalogJson = readJson(CATALOG_PATH)
        val entryArray = catalogJson.getJSONArray("drawings")

        val entries = buildList {
            for (index in 0 until entryArray.length()) {
                val item = entryArray.getJSONObject(index)
                add(
                    DrawingCatalogEntry(
                        id = item.getString("id"),
                        title = item.getString("title"),
                        category = item.getString("category"),
                        assetPath = item.getString("asset"),
                    ),
                )
            }
        }
        return DrawingCatalog(entries = entries)
    }

    private fun parseDrawing(entry: DrawingCatalogEntry): DrawingDefinition {
        val json = readJson(entry.assetPath)
        val viewBoxJson = json.getJSONObject("viewBox")
        val regionArray = json.getJSONArray("regions")
        val outlineArray = json.optJSONArray("outlines")
        val lineArtJson = json.optJSONObject("lineArt")

        val regions = buildList {
            for (index in 0 until regionArray.length()) {
                val region = regionArray.getJSONObject(index)
                add(
                    DrawingRegion(
                        id = region.getString("id"),
                        pathData = region.getString("path"),
                        defaultColor = Color.parseColor(region.getString("defaultColor")),
                    ),
                )
            }
        }

        val outlines = buildList {
            if (outlineArray != null) {
                for (index in 0 until outlineArray.length()) {
                    add(outlineArray.getString(index))
                }
            }
        }

        return DrawingDefinition(
            id = json.getString("id"),
            title = json.optString("title", entry.title),
            viewBox = DrawingViewBox(
                width = viewBoxJson.getDouble("width").toFloat(),
                height = viewBoxJson.getDouble("height").toFloat(),
            ),
            regions = regions,
            outlinePaths = outlines,
            rasterLineArt = lineArtJson?.let { lineArt ->
                RasterLineArt(
                    assetPath = lineArt.getString("asset"),
                    width = lineArt.getInt("width"),
                    height = lineArt.getInt("height"),
                )
            },
            contentVersion = json.optInt("contentVersion", 1),
        ).withColorableBackground()
    }

    private fun readJson(path: String): JSONObject =
        assets.open(path).bufferedReader().use { reader ->
            JSONObject(reader.readText())
        }

    private companion object {
        const val CATALOG_PATH = "catalog/catalog.json"
        const val DEFINITION_CACHE_SIZE = 8
    }
}
