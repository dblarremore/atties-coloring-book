package com.hayesbh.averyscoloringbook.model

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
    val contentVersion: Int = 1,
)

data class DrawingViewBox(
    val width: Float,
    val height: Float,
)

data class DrawingRegion(
    val id: String,
    val pathData: String,
    val defaultColor: Int,
)
