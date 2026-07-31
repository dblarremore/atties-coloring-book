package com.hayesbh.averyscoloringbook.model

const val PAGE_BACKGROUND_REGION_ID = "page_background"

data class DrawingCatalog(
    val entries: List<DrawingCatalogEntry>,
) {
    private val entriesById = entries.associateBy(DrawingCatalogEntry::id)

    init {
        require(entriesById.size == entries.size) {
            "Drawing catalog contains duplicate ids"
        }
    }

    fun entry(drawingId: String): DrawingCatalogEntry? =
        entriesById[drawingId]
}

data class DrawingCatalogEntry(
    val id: String,
    val title: String,
    val category: String,
    val assetPath: String,
)

data class DrawingDefinition(
    val id: String,
    val title: String,
    val viewBox: DrawingViewBox,
    val regions: List<DrawingRegion>,
    val outlinePaths: List<String>,
    val rasterLineArt: RasterLineArt? = null,
    val contentVersion: Int = 1,
)

data class RasterLineArt(
    val assetPath: String,
    val width: Int,
    val height: Int,
)

data class DrawingViewBox(
    val width: Float,
    val height: Float,
)

data class DrawingRegion(
    val id: String,
    val pathData: String,
    val defaultColor: Int,
    val isBackground: Boolean = false,
)

fun DrawingDefinition.withColorableBackground(
    defaultColor: Int = 0xFFFFFFFF.toInt(),
): DrawingDefinition {
    require(regions.none { it.id == PAGE_BACKGROUND_REGION_ID }) {
        "$PAGE_BACKGROUND_REGION_ID is reserved for the page background"
    }
    val background = DrawingRegion(
        id = PAGE_BACKGROUND_REGION_ID,
        pathData = "M 0 0 H ${viewBox.width} V ${viewBox.height} H 0 Z",
        defaultColor = defaultColor,
        isBackground = true,
    )
    return copy(regions = listOf(background) + regions)
}
