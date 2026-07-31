package com.hayesbh.averyscoloringbook.engine

import android.graphics.Path
import androidx.core.graphics.PathParser
import com.hayesbh.averyscoloringbook.model.DrawingDefinition
import com.hayesbh.averyscoloringbook.model.DrawingRegion

internal data class CompiledRegionPath(
    val region: DrawingRegion,
    val path: Path,
)

/**
 * Compiles region paths and turns the synthetic page rectangle into the
 * actual background surface: the page minus every foreground region.
 */
internal fun compileRegionPaths(
    definition: DrawingDefinition,
): List<CompiledRegionPath> {
    val compiled = definition.regions.map { region ->
        CompiledRegionPath(
            region = region,
            path = requireNotNull(
                PathParser.createPathFromPathData(region.pathData),
            ) {
                "Invalid path for ${definition.id}/${region.id}"
            },
        )
    }
    val backgrounds = compiled.filter { it.region.isBackground }
    require(backgrounds.size <= 1) {
        "${definition.id} contains more than one background region"
    }
    backgrounds.singleOrNull()?.let { background ->
        compiled.asSequence()
            .filterNot { it.region.isBackground }
            .forEach { foreground ->
                check(
                    background.path.op(
                        foreground.path,
                        Path.Op.DIFFERENCE,
                    ),
                ) {
                    "Cannot subtract ${foreground.region.id} from the background"
                }
            }
    }
    return compiled.sortedBy { !it.region.isBackground }
}
