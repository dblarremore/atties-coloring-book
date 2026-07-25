package com.hayesbh.averyscoloringbook.model

data class DrawingCatalog(
    val entries: List<DrawingCatalogEntry>,
    val drawingsById: Map<String, DrawingDefinition>,
)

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
