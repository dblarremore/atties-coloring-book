import {
  CHECKPOINT_MAX_LONG_EDGE,
  DETAIL_OUTLINE_WIDTH,
  LINE_COLOR,
  OUTLINE_WIDTH,
  PAPER_COLOR,
  PREVIEW_HEIGHT,
  PREVIEW_WIDTH,
} from "../model/constants.js";
import { CommandType } from "../model/commands.js";
import {
  computePointsBounds,
  createCanvasEffectStyle,
  drawFillSparkles,
  drawStrokeSparkles,
} from "./effects.js";

const DOT_EPSILON = 0.1;

/**
 * Computes aspect-fit viewport placement inside (viewWidth, viewHeight).
 */
export function calculateViewportPlacement(viewWidth, viewHeight, contentWidth, contentHeight) {
  if (viewWidth <= 0 || viewHeight <= 0 || contentWidth <= 0 || contentHeight <= 0) {
    return { left: 0, top: 0, width: 0, height: 0, scale: 1 };
  }
  const scale = Math.min(viewWidth / contentWidth, viewHeight / contentHeight);
  const width = contentWidth * scale;
  const height = contentHeight * scale;
  const left = (viewWidth - width) / 2;
  const top = (viewHeight - height) / 2;
  return { left, top, width, height, scale };
}

/**
 * Computes checkpoint bitmap dimensions capped at CHECKPOINT_MAX_LONG_EDGE.
 */
export function computeCheckpointDimensions(viewBox) {
  const { width, height } = viewBox;
  const longEdge = Math.max(width, height);
  if (longEdge <= CHECKPOINT_MAX_LONG_EDGE) {
    return { width: Math.round(width), height: Math.round(height) };
  }
  const scale = CHECKPOINT_MAX_LONG_EDGE / longEdge;
  return {
    width: Math.max(1, Math.round(width * scale)),
    height: Math.max(1, Math.round(height * scale)),
  };
}

function boundsOverlap(a, b) {
  if (!a || !b) return true;
  return a.left <= b.right && a.right >= b.left && a.top <= b.bottom && a.bottom >= b.top;
}

/**
 * Compiles SVG path strings into Path2D instances for fast rendering & hit-testing,
 * and precomputes overlapping foreground regions for crisp occlusion & stay-in-lines clipping.
 */
export function compileDrawing(definition) {
  const regions = definition.regions.map((region, index) => ({
    ...region,
    index,
    path2d: new Path2D(region.pathData),
    occluders: [],
  }));

  for (let i = 0; i < regions.length; i += 1) {
    const current = regions[i];
    for (let j = i + 1; j < regions.length; j += 1) {
      const above = regions[j];
      if (current.isBackground || boundsOverlap(current.bounds, above.bounds)) {
        current.occluders.push(above);
      }
    }
  }

  const regionsById = new Map(regions.map((r) => [r.id, r]));
  const outlines = definition.outlinePaths.map((d) => new Path2D(d));
  return {
    definition,
    regions,
    regionsById,
    outlines,
    lineArtCache: new Map(),
  };
}

/**
 * Builds (and caches) an occluded vector line-art layer so foreground regions
 * cleanly hide background region outlines instead of showing X-ray wireframes.
 */
function getOccludedLineArtCanvas(compiledDrawing, maxLongEdge = 2048) {
  if (typeof document === "undefined") return null;
  const cached = compiledDrawing.lineArtCache.get(maxLongEdge);
  if (cached) return cached;

  const { width: vbW, height: vbH } = compiledDrawing.definition.viewBox;
  const longEdge = Math.max(vbW, vbH);
  const scale = longEdge > maxLongEdge ? maxLongEdge / longEdge : 1;
  const canvas = document.createElement("canvas");
  canvas.width = Math.max(1, Math.round(vbW * scale));
  canvas.height = Math.max(1, Math.round(vbH * scale));
  const lctx = canvas.getContext("2d");

  lctx.save();
  lctx.scale(canvas.width / vbW, canvas.height / vbH);
  lctx.lineCap = "round";
  lctx.lineJoin = "round";

  for (const region of compiledDrawing.regions) {
    if (region.isBackground) continue;
    // Erase any earlier (background) region outlines covered by this foreground shape
    lctx.globalCompositeOperation = "destination-out";
    lctx.fillStyle = "#000000";
    lctx.fill(region.path2d);

    // Stroke this foreground region's own crisp outline
    lctx.globalCompositeOperation = "source-over";
    lctx.strokeStyle = LINE_COLOR;
    lctx.lineWidth = OUTLINE_WIDTH;
    lctx.stroke(region.path2d);
  }

  // Detail outlines (smiles, whiskers, stripes, etc.) render above region outlines
  lctx.globalCompositeOperation = "source-over";
  lctx.strokeStyle = LINE_COLOR;
  lctx.lineWidth = DETAIL_OUTLINE_WIDTH;
  for (const outline of compiledDrawing.outlines) {
    lctx.stroke(outline);
  }
  lctx.restore();

  compiledDrawing.lineArtCache.set(maxLongEdge, canvas);
  return canvas;
}

/**
 * Replays checkpoint + command tail into derived render state.
 */
export function deriveArtworkState(compiledDrawing, session, hasCheckpointCanvas = false) {
  const checkpoint = session?.checkpoint || {};
  const regionColors = new Map(Object.entries(checkpoint.regionColors || {}));
  const regionEffects = new Map(Object.entries(checkpoint.regionEffects || {}));
  const strokes = [];
  let showCheckpoint = (checkpoint.revision || 0) > 0 && hasCheckpointCanvas;

  for (const command of session?.commands || []) {
    switch (command.type) {
      case CommandType.ADD_STROKE:
        if (
          command.points?.length > 0 &&
          (!command.clippedRegionId || compiledDrawing.regionsById.has(command.clippedRegionId))
        ) {
          strokes.push({
            points: command.points,
            color: command.color,
            width: command.width,
            clippedRegionId: command.clippedRegionId || null,
            erasing: false,
            effectStyle: null,
          });
        }
        break;

      case CommandType.ADD_EFFECT_STROKE:
        if (
          command.points?.length > 0 &&
          (!command.clippedRegionId || compiledDrawing.regionsById.has(command.clippedRegionId))
        ) {
          strokes.push({
            points: command.points,
            color: command.style.primaryColor,
            width: command.width,
            clippedRegionId: command.clippedRegionId || null,
            erasing: false,
            effectStyle: command.style,
          });
        }
        break;

      case CommandType.ERASE_STROKE:
        if (
          command.points?.length > 0 &&
          (!command.clippedRegionId || compiledDrawing.regionsById.has(command.clippedRegionId))
        ) {
          strokes.push({
            points: command.points,
            color: "#000000",
            width: command.width,
            clippedRegionId: command.clippedRegionId || null,
            erasing: true,
            effectStyle: null,
          });
        }
        break;

      case CommandType.SET_REGION_COLOR:
        if (compiledDrawing.regionsById.has(command.regionId)) {
          regionColors.set(command.regionId, command.color);
          regionEffects.delete(command.regionId);
        }
        break;

      case CommandType.SET_REGION_EFFECT:
        if (compiledDrawing.regionsById.has(command.regionId)) {
          regionColors.delete(command.regionId);
          regionEffects.set(command.regionId, command.style);
        }
        break;

      case CommandType.CLEAR_PAGE:
        regionColors.clear();
        regionEffects.clear();
        strokes.length = 0;
        showCheckpoint = false;
        break;

      default:
        break;
    }
  }

  return {
    regionColors,
    regionEffects,
    strokes,
    showCheckpoint,
  };
}

function hasVariableWidth(points) {
  if (!points || points.length < 2) return false;
  let firstW = null;
  for (const pt of points) {
    if (typeof pt.w === "number") {
      if (firstW === null) {
        firstW = pt.w;
      } else if (Math.abs(pt.w - firstW) > 0.5) {
        return true;
      }
    }
  }
  return false;
}

function strokeGeometryOnContext(ctx, stroke) {
  const { points, width, color, erasing, effectStyle } = stroke;
  ctx.lineCap = "round";
  ctx.lineJoin = "round";

  if (erasing) {
    ctx.strokeStyle = "#000000";
  } else if (effectStyle) {
    const bounds = computePointsBounds(points, width / 2);
    ctx.strokeStyle = createCanvasEffectStyle(ctx, bounds, effectStyle);
  } else {
    ctx.strokeStyle = color;
  }

  if (points.length === 1) {
    const p = points[0];
    ctx.lineWidth = typeof p.w === "number" ? p.w : width;
    ctx.beginPath();
    ctx.moveTo(p.x, p.y);
    ctx.lineTo(p.x + DOT_EPSILON, p.y);
    ctx.stroke();
  } else if (hasVariableWidth(points)) {
    // Variable Apple Pencil pressure stroke: smooth round-capped segments
    for (let i = 1; i < points.length; i += 1) {
      const prev = points[i - 1];
      const curr = points[i];
      const w0 = typeof prev.w === "number" ? prev.w : width;
      const w1 = typeof curr.w === "number" ? curr.w : width;
      ctx.lineWidth = (w0 + w1) / 2;
      ctx.beginPath();
      ctx.moveTo(prev.x, prev.y);
      ctx.lineTo(curr.x, curr.y);
      ctx.stroke();
    }
  } else {
    ctx.lineWidth = typeof points[0].w === "number" ? points[0].w : width;
    ctx.beginPath();
    ctx.moveTo(points[0].x, points[0].y);
    if (points.length === 2) {
      ctx.lineTo(points[1].x, points[1].y);
    } else {
      // Smooth quadratic midpoint curve for silky strokes
      for (let i = 1; i < points.length - 1; i += 1) {
        const midX = (points[i].x + points[i + 1].x) / 2;
        const midY = (points[i].y + points[i + 1].y) / 2;
        ctx.quadraticCurveTo(points[i].x, points[i].y, midX, midY);
      }
      const last = points[points.length - 1];
      ctx.lineTo(last.x, last.y);
    }
    ctx.stroke();
  }

  if (!erasing && effectStyle) {
    drawStrokeSparkles(ctx, points, width, effectStyle);
  }
}

let sharedMaskCanvas = null;

/**
 * Draws a single stroke (solid, gradient, sparkle, or destination-out eraser)
 * onto an isolated stroke canvas context in canonical drawing coordinates.
 * When clipped to a region that has foreground occluders above it, masks out
 * those higher regions so strokes stay cleanly behind foreground shapes.
 */
export function drawStrokeOnLayer(ctx, compiledDrawing, stroke) {
  const { points, clippedRegionId, erasing } = stroke;
  if (!points || points.length === 0) return;

  const clippedRegion = clippedRegionId ? compiledDrawing.regionsById.get(clippedRegionId) : null;

  if (clippedRegion && clippedRegion.occluders?.length > 0 && typeof document !== "undefined") {
    const { width: vbW, height: vbH } = compiledDrawing.definition.viewBox;
    const dims = computeCheckpointDimensions(compiledDrawing.definition.viewBox);
    if (!sharedMaskCanvas) {
      sharedMaskCanvas = document.createElement("canvas");
    }
    if (sharedMaskCanvas.width !== dims.width || sharedMaskCanvas.height !== dims.height) {
      sharedMaskCanvas.width = dims.width;
      sharedMaskCanvas.height = dims.height;
    }
    const mctx = sharedMaskCanvas.getContext("2d");
    mctx.save();
    mctx.setTransform(1, 0, 0, 1, 0, 0);
    mctx.clearRect(0, 0, sharedMaskCanvas.width, sharedMaskCanvas.height);
    mctx.scale(sharedMaskCanvas.width / vbW, sharedMaskCanvas.height / vbH);

    mctx.save();
    mctx.clip(clippedRegion.path2d);
    strokeGeometryOnContext(mctx, stroke);
    mctx.restore();

    // Punch out any foreground regions that sit above this clipped region
    mctx.globalCompositeOperation = "destination-out";
    mctx.fillStyle = "#000000";
    for (const occluder of clippedRegion.occluders) {
      mctx.fill(occluder.path2d);
    }
    mctx.restore();

    ctx.save();
    ctx.globalCompositeOperation = erasing ? "destination-out" : "source-over";
    ctx.drawImage(sharedMaskCanvas, 0, 0, vbW, vbH);
    ctx.restore();
    return;
  }

  ctx.save();
  if (clippedRegion) {
    ctx.clip(clippedRegion.path2d);
  }
  if (erasing) {
    ctx.globalCompositeOperation = "destination-out";
  }
  strokeGeometryOnContext(ctx, stroke);
  ctx.restore();
}

/**
 * Creates a transparent checkpoint canvas sized for the drawing.
 */
export function createCheckpointCanvas(definition) {
  const dims = computeCheckpointDimensions(definition.viewBox);
  const canvas = document.createElement("canvas");
  canvas.width = dims.width;
  canvas.height = dims.height;
  return canvas;
}

/**
 * Applies compacted history deltas onto the persistent checkpoint canvas.
 */
export function applyCheckpointDeltas(checkpointCanvas, compiledDrawing, deltas) {
  if (!checkpointCanvas || !deltas || deltas.length === 0) return;
  const ctx = checkpointCanvas.getContext("2d");
  const { width: vbW, height: vbH } = compiledDrawing.definition.viewBox;
  const scaleX = checkpointCanvas.width / vbW;
  const scaleY = checkpointCanvas.height / vbH;

  ctx.save();
  ctx.scale(scaleX, scaleY);
  for (const delta of deltas) {
    const cmd = delta.command;
    if (cmd.type === CommandType.CLEAR_PAGE) {
      ctx.save();
      ctx.setTransform(1, 0, 0, 1, 0, 0);
      ctx.clearRect(0, 0, checkpointCanvas.width, checkpointCanvas.height);
      ctx.restore();
    } else if (cmd.type === CommandType.ADD_STROKE) {
      drawStrokeOnLayer(ctx, compiledDrawing, {
        points: cmd.points,
        color: cmd.color,
        width: cmd.width,
        clippedRegionId: cmd.clippedRegionId || null,
        erasing: false,
        effectStyle: null,
      });
    } else if (cmd.type === CommandType.ADD_EFFECT_STROKE) {
      drawStrokeOnLayer(ctx, compiledDrawing, {
        points: cmd.points,
        color: cmd.style.primaryColor,
        width: cmd.width,
        clippedRegionId: cmd.clippedRegionId || null,
        erasing: false,
        effectStyle: cmd.style,
      });
    } else if (cmd.type === CommandType.ERASE_STROKE) {
      drawStrokeOnLayer(ctx, compiledDrawing, {
        points: cmd.points,
        color: "#000000",
        width: cmd.width,
        clippedRegionId: cmd.clippedRegionId || null,
        erasing: true,
        effectStyle: null,
      });
    }
  }
  ctx.restore();
}

/**
 * Renders the full coloring page into `ctx` in canonical drawing coordinates
 * (caller applies viewport transform before calling, or draws 1:1 for export).
 */
export function renderCompiledDrawing(ctx, compiledDrawing, derivedState, options = {}) {
  const {
    strokeLayerCanvas = null,
    checkpointCanvas = null,
    pendingStroke = null,
    rasterLineArtImage = null,
  } = options;
  const { viewBox } = compiledDrawing.definition;

  ctx.save();
  ctx.beginPath();
  ctx.rect(0, 0, viewBox.width, viewBox.height);
  ctx.clip();

  // 1. Paper base
  ctx.fillStyle = PAPER_COLOR;
  ctx.fillRect(0, 0, viewBox.width, viewBox.height);

  // 2. Filled regions (background first, then foreground shapes)
  for (const region of compiledDrawing.regions) {
    const effectStyle = derivedState.regionEffects.get(region.id);
    if (effectStyle) {
      ctx.fillStyle = createCanvasEffectStyle(ctx, region.bounds, effectStyle);
    } else {
      ctx.fillStyle = derivedState.regionColors.get(region.id) || region.defaultColor;
    }
    ctx.fill(region.path2d);
    if (effectStyle) {
      drawFillSparkles(ctx, region.path2d, region.bounds, effectStyle);
    }
  }

  // 3. Isolated stroke layer (checkpoint + committed strokes + pending stroke)
  const hasStrokes = derivedState.showCheckpoint || derivedState.strokes.length > 0 || Boolean(pendingStroke);
  if (hasStrokes) {
    const layer = strokeLayerCanvas || document.createElement("canvas");
    const layerDims = computeCheckpointDimensions(viewBox);
    if (layer.width !== layerDims.width || layer.height !== layerDims.height) {
      layer.width = layerDims.width;
      layer.height = layerDims.height;
    }
    const lctx = layer.getContext("2d");
    lctx.save();
    lctx.setTransform(1, 0, 0, 1, 0, 0);
    lctx.clearRect(0, 0, layer.width, layer.height);
    lctx.scale(layer.width / viewBox.width, layer.height / viewBox.height);

    if (derivedState.showCheckpoint && checkpointCanvas) {
      lctx.drawImage(checkpointCanvas, 0, 0, viewBox.width, viewBox.height);
    }
    for (const stroke of derivedState.strokes) {
      drawStrokeOnLayer(lctx, compiledDrawing, stroke);
    }
    if (pendingStroke) {
      drawStrokeOnLayer(lctx, compiledDrawing, pendingStroke);
    }
    lctx.restore();

    ctx.drawImage(layer, 0, 0, viewBox.width, viewBox.height);
  }

  // 4. Vector line art rendered ABOVE color (skipped when a raster lineArt PNG supplies the ink)
  if (!compiledDrawing.definition.rasterLineArt) {
    const lineArtCanvas = getOccludedLineArtCanvas(
      compiledDrawing,
      options.lineArtMaxLongEdge || 2048,
    );
    if (lineArtCanvas) {
      ctx.drawImage(lineArtCanvas, 0, 0, viewBox.width, viewBox.height);
    } else {
      ctx.strokeStyle = LINE_COLOR;
      ctx.lineCap = "round";
      ctx.lineJoin = "round";
      ctx.lineWidth = OUTLINE_WIDTH;
      for (const region of compiledDrawing.regions) {
        if (!region.isBackground) {
          ctx.stroke(region.path2d);
        }
      }
      ctx.lineWidth = DETAIL_OUTLINE_WIDTH;
      for (const outline of compiledDrawing.outlines) {
        ctx.stroke(outline);
      }
    }
  }

  // 5. Optional multiply-blended raster line art overlay (ready for future custom photos!)
  if (rasterLineArtImage) {
    ctx.save();
    ctx.globalCompositeOperation = compiledDrawing.definition.rasterLineArt?.blendMode || "multiply";
    ctx.drawImage(rasterLineArtImage, 0, 0, viewBox.width, viewBox.height);
    ctx.restore();
  }

  ctx.restore();
}

/**
 * Renders a crisp saved thumbnail preview (512x384) as a Blob (WebP with PNG fallback).
 */
export async function renderPreviewBlob(
  compiledDrawing,
  session,
  checkpointCanvas = null,
  rasterLineArtImage = null,
  targetWidth = PREVIEW_WIDTH,
  targetHeight = PREVIEW_HEIGHT,
) {
  const canvas = document.createElement("canvas");
  canvas.width = targetWidth;
  canvas.height = targetHeight;
  const ctx = canvas.getContext("2d");
  ctx.fillStyle = PAPER_COLOR;
  ctx.fillRect(0, 0, targetWidth, targetHeight);

  const { viewBox } = compiledDrawing.definition;
  const placement = calculateViewportPlacement(targetWidth, targetHeight, viewBox.width, viewBox.height);
  const derived = deriveArtworkState(compiledDrawing, session, Boolean(checkpointCanvas));

  ctx.save();
  ctx.translate(placement.left, placement.top);
  ctx.scale(placement.scale, placement.scale);
  renderCompiledDrawing(ctx, compiledDrawing, derived, {
    checkpointCanvas,
    rasterLineArtImage,
    lineArtMaxLongEdge: Math.max(targetWidth, targetHeight),
  });
  ctx.restore();

  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (blob) {
          resolve(blob);
        } else {
          reject(new Error("Could not encode preview image"));
        }
      },
      "image/png",
    );
  });
}

/**
 * Renders a full-resolution PNG export Blob of the drawing.
 */
export async function renderExportPngBlob(
  compiledDrawing,
  session,
  checkpointCanvas = null,
  rasterLineArtImage = null,
) {
  const { viewBox } = compiledDrawing.definition;
  const canvas = document.createElement("canvas");
  canvas.width = Math.round(viewBox.width);
  canvas.height = Math.round(viewBox.height);
  const ctx = canvas.getContext("2d");
  const derived = deriveArtworkState(compiledDrawing, session, Boolean(checkpointCanvas));

  renderCompiledDrawing(ctx, compiledDrawing, derived, {
    checkpointCanvas,
    rasterLineArtImage,
    lineArtMaxLongEdge: Math.max(canvas.width, canvas.height),
  });

  return new Promise((resolve, reject) => {
    canvas.toBlob(
      (blob) => {
        if (blob) {
          resolve({ blob, width: canvas.width, height: canvas.height });
        } else {
          reject(new Error("Could not encode PNG export"));
        }
      },
      "image/png",
    );
  });
}
