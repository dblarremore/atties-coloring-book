package com.hayesbh.averyscoloringbook.data

import android.content.res.AssetManager
import android.graphics.Color
import com.hayesbh.averyscoloringbook.model.DrawingCatalog
import com.hayesbh.averyscoloringbook.model.DrawingCatalogEntry
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingRegion
import com.hayesbh.averyscoloringbook.model.DrawingViewBox
import org.json.JSONObject

class AssetCatalogRepository(
    private val assets: AssetManager,
) {
    fun load(): DrawingCatalog {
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

        val drawings = entries.associate { entry ->
            entry.id to loadDrawing(entry)
        }
        return DrawingCatalog(entries = entries, drawingsById = drawings)
    }

    private fun loadDrawing(entry: DrawingCatalogEntry): DrawingDefinition {
        val json = readJson(entry.assetPath)
        val viewBoxJson = json.getJSONObject("viewBox")
        val regionArray = json.getJSONArray("regions")
        val outlineArray = json.optJSONArray("outlines")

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
            contentVersion = json.optInt("contentVersion", 1),
        )
    }

    private fun readJson(path: String): JSONObject =
        assets.open(path).bufferedReader().use { reader ->
            JSONObject(reader.readText())
        }

    private companion object {
        const val CATALOG_PATH = "catalog/catalog.json"
    }
}
