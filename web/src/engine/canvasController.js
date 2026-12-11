import {
  BrushWidth,
  DrawingEffect,
  DrawingTool,
  PAGE_SURROUND_COLOR,
  PALETTE,
} from "../model/constants.js";
import { ArtworkHistory, CommandType, createEmptySession } from "../model/commands.js";
import { areEffectStylesEqual, computeEffectSeed, createArtworkEffectStyle } from "./effects.js";
import {
  applyCheckpointDeltas,
  calculateViewportPlacement,
  compileDrawing,
  createCheckpointCanvas,
  deriveArtworkState,
  renderCompiledDrawing,
} from "./renderer.js";
import { PointerInputController } from "./pointerInput.js";

/**
 * Interactive HiDPI Canvas controller for Attie's Coloring Book.
 * Coordinates viewport transforms, identity-matrix region hit-testing,
 * Apple Pencil & touch input, undo/redo history, and checkpoint flattening.
 */
export class ColoringCanvasController {
  constructor(canvas, callbacks = {}) {
    this.canvas = canvas;
    this.ctx = canvas.getContext("2d");
    this.callbacks = callbacks;

    // Dedicated 1x1 identity-transform canvas for DPR-independent region hit testing
    this.hitCanvas = document.createElement("canvas");
    this.hitCanvas.width = 1;
    this.hitCanvas.height = 1;
    this.hitCtx = this.hitCanvas.getContext("2d");

    // Reusable offscreen stroke layer canvas
    this.strokeLayerCanvas = document.createElement("canvas");

    this.history = new ArtworkHistory();
    this.compiledDrawing = null;
    this.rasterLineArtImage = null;
    this.checkpointCanvas = null;
    this.derivedState = null;
    this.pendingStroke = null;
    this.placement = { left: 0, top: 0, width: 0, height: 0, scale: 1 };
    this.cssWidth = 0;
    this.cssHeight = 0;
    this.dpr = 1;
    this.rafId = null;

    this.selectedTool = DrawingTool.BRUSH;
    this.selectedColor = PALETTE[0].hex;
    this.selectedWidth = BrushWidth.MEDIUM;
    this.selectedEffect = DrawingEffect.SOLID;
    this.strictMode = true;
    this.pencilOnly = false;
    this.pressureSensitivity = true;
    this.isInteractive = true;

    this.pointerController = new PointerInputController({
      onStart: (point, pointerType) => this.handleInputStart(point, pointerType),
      onMove: (points) => this.handleInputMove(points),
      onEnd: (finalPoint) => this.handleInputEnd(finalPoint),
      onCancel: () => this.handleInputCancel(),
    });

    this.boundPointerDown = (e) => this.onPointerDown(e);
    this.boundPointerMove = (e) => this.onPointerMove(e);
    this.boundPointerUp = (e) => this.onPointerUp(e);
    this.boundPointerCancel = (e) => this.onPointerCancel(e);
    this.boundPreventDefault = (e) => e.preventDefault();

    this.bindEvents();
  }

  bindEvents() {
    this.canvas.addEventListener("pointerdown", this.boundPointerDown);
    this.canvas.addEventListener("pointermove", this.boundPointerMove);
    this.canvas.addEventListener("pointerup", this.boundPointerUp);
    this.canvas.addEventListener("pointercancel", this.boundPointerCancel);

    // Prevent Safari iPadOS scroll/zoom/callout/Scribble interference on canvas
    this.canvas.addEventListener("touchstart", this.boundPreventDefault, { passive: false });
    this.canvas.addEventListener("touchmove", this.boundPreventDefault, { passive: false });
    this.canvas.addEventListener("gesturestart", this.boundPreventDefault, { passive: false });
    this.canvas.addEventListener("gesturechange", this.boundPreventDefault, { passive: false });
    this.canvas.addEventListener("contextmenu", this.boundPreventDefault);

    this.resizeObserver = new ResizeObserver(() => this.resize());
    this.resizeObserver.observe(this.canvas);
    this.resize();
  }

  destroy() {
    if (this.rafId !== null) {
      cancelAnimationFrame(this.rafId);
      this.rafId = null;
    }
    this.resizeObserver?.disconnect();
    this.canvas.removeEventListener("pointerdown", this.boundPointerDown);
    this.canvas.removeEventListener("pointermove", this.boundPointerMove);
    this.canvas.removeEventListener("pointerup", this.boundPointerUp);
    this.canvas.removeEventListener("pointercancel", this.boundPointerCancel);
    this.canvas.removeEventListener("touchstart", this.boundPreventDefault);
    this.canvas.removeEventListener("touchmove", this.boundPreventDefault);
    this.canvas.removeEventListener("gesturestart", this.boundPreventDefault);
    this.canvas.removeEventListener("gesturechange", this.boundPreventDefault);
    this.canvas.removeEventListener("contextmenu", this.boundPreventDefault);
  }

  setToolConfig({ tool, color, width, effect, strictMode, pencilOnly, pressureSensitivity } = {}) {
    if (tool !== undefined) this.selectedTool = tool;
    if (color !== undefined) this.selectedColor = color;
    if (width !== undefined) this.selectedWidth = width;
    if (effect !== undefined) this.selectedEffect = effect;
    if (strictMode !== undefined) this.strictMode = strictMode;
    if (pencilOnly !== undefined) this.pencilOnly = pencilOnly;
    if (pressureSensitivity !== undefined) this.pressureSensitivity = pressureSensitivity;

    this.pointerController.configure({
      pencilOnly: this.pencilOnly,
      pressureSensitivity: this.pressureSensitivity,
      baseWidth: this.selectedWidth,
    });
  }

  setDrawing(definition, session = null, checkpointCanvas = null, rasterLineArtImage = null) {
    this.compiledDrawing = compileDrawing(definition);
    this.rasterLineArtImage = rasterLineArtImage;
    this.checkpointCanvas = checkpointCanvas;
    if ((session?.checkpoint?.revision || 0) > 0 && !this.checkpointCanvas) {
      this.checkpointCanvas = createCheckpointCanvas(definition);
    }
    this.history.restore(session || createEmptySession());
    this.pendingStroke = null;
    this.pointerController.resetActive();
    this.rebuildDerivedState();
    this.updateViewport();
    this.notifyHistory();
    this.renderNow();
  }

  getCompiledDrawing() {
    return this.compiledDrawing;
  }

  getSession() {
    return this.history.snapshot();
  }

  getCheckpointCanvas() {
    return this.checkpointCanvas;
  }

  getViewportPlacement() {
    return { ...this.placement };
  }

  resize() {
    const rect = this.canvas.getBoundingClientRect();
    const cssWidth = Math.max(1, Math.round(rect.width));
    const cssHeight = Math.max(1, Math.round(rect.height));
    const dpr = Math.min(3, window.devicePixelRatio || 1);

    if (
      cssWidth === this.cssWidth &&
      cssHeight === this.cssHeight &&
      dpr === this.dpr
    ) {
      return;
    }

    this.cssWidth = cssWidth;
    this.cssHeight = cssHeight;
    this.dpr = dpr;
    this.canvas.width = Math.round(cssWidth * dpr);
    this.canvas.height = Math.round(cssHeight * dpr);
    this.updateViewport();
    this.renderNow();
  }

  updateViewport() {
    if (!this.compiledDrawing || this.cssWidth <= 0 || this.cssHeight <= 0) return;
    const { width, height } = this.compiledDrawing.definition.viewBox;
    this.placement = calculateViewportPlacement(this.cssWidth, this.cssHeight, width, height);
  }

  mapClientToDrawing(clientX, clientY) {
    if (!this.compiledDrawing || this.placement.scale <= 0) return null;
    const rect = this.canvas.getBoundingClientRect();
    const localX = clientX - rect.left;
    const localY = clientY - rect.top;
    const drawingX = (localX - this.placement.left) / this.placement.scale;
    const drawingY = (localY - this.placement.top) / this.placement.scale;
    const { width, height } = this.compiledDrawing.definition.viewBox;
    if (drawingX < 0 || drawingY < 0 || drawingX > width || drawingY > height) {
      return null;
    }
    return { x: drawingX, y: drawingY };
  }

  findRegionAt(drawingX, drawingY) {
    if (!this.compiledDrawing) return null;
    const { regions } = this.compiledDrawing;
    // Test foreground regions first, background last
    for (let i = regions.length - 1; i >= 0; i -= 1) {
      const region = regions[i];
      if (this.hitCtx.isPointInPath(region.path2d, drawingX, drawingY)) {
        return region;
      }
    }
    return null;
  }

  onPointerDown(event) {
    if (!this.isInteractive || !this.compiledDrawing) return;
    event.preventDefault();
    const accepted = this.pointerController.handlePointerDown(
      event,
      (cx, cy) => this.mapClientToDrawing(cx, cy),
    );
    if (accepted && this.pointerController.activePointerId === event.pointerId) {
      try {
        this.canvas.setPointerCapture(event.pointerId);
      } catch {
        // Synthetic events in tests may not support pointer capture
      }
    }
  }

  onPointerMove(event) {
    if (!this.isInteractive || !this.compiledDrawing) return;
    if (this.pointerController.activePointerId === event.pointerId) {
      event.preventDefault();
      this.pointerController.handlePointerMove(event, (cx, cy) =>
        this.mapClientToDrawing(cx, cy),
      );
    }
  }

  onPointerUp(event) {
    if (this.pointerController.activePointerId === event.pointerId) {
      event.preventDefault();
      this.pointerController.handlePointerUp(event, (cx, cy) =>
        this.mapClientToDrawing(cx, cy),
      );
      try {
        if (this.canvas.hasPointerCapture?.(event.pointerId)) {
          this.canvas.releasePointerCapture(event.pointerId);
        }
      } catch {
        // Ignore
      }
    }
  }

  onPointerCancel(event) {
    if (this.pointerController.activePointerId === event.pointerId) {
      this.pointerController.handlePointerCancel(event);
    }
  }

  handleInputStart(point, _pointerType) {
    const hitRegion = this.findRegionAt(point.x, point.y);

    if (this.selectedTool === DrawingTool.FILL) {
      if (hitRegion) {
        const seed = computeEffectSeed({
          drawingId: this.compiledDrawing.definition.id,
          scope: hitRegion.id,
          colorHex: this.selectedColor,
          effect: this.selectedEffect,
        });
        const effectStyle = createArtworkEffectStyle(
          this.selectedEffect,
          this.selectedColor,
          seed,
        );
        const currentColor =
          this.derivedState.regionColors.get(hitRegion.id) || hitRegion.defaultColor;
        const currentEffect = this.derivedState.regionEffects.get(hitRegion.id) || null;
        const alreadySame = effectStyle
          ? areEffectStylesEqual(currentEffect, effectStyle)
          : !currentEffect && currentColor === this.selectedColor;

        if (!alreadySame) {
          if (effectStyle) {
            this.commit({
              type: CommandType.SET_REGION_EFFECT,
              regionId: hitRegion.id,
              style: effectStyle,
            });
          } else {
            this.commit({
              type: CommandType.SET_REGION_COLOR,
              regionId: hitRegion.id,
              color: this.selectedColor,
            });
          }
        }
      }
      return "tap";
    }

    if (this.strictMode && !hitRegion) {
      return false;
    }

    const erasing = this.selectedTool === DrawingTool.ERASER;
    const effectStyle =
      this.selectedTool === DrawingTool.BRUSH
        ? createArtworkEffectStyle(
            this.selectedEffect,
            this.selectedColor,
            computeEffectSeed({
              drawingId: this.compiledDrawing.definition.id,
              scope: hitRegion?.id || "",
              colorHex: this.selectedColor,
              effect: this.selectedEffect,
              revision: this.history.revision,
              point,
            }),
          )
        : null;

    this.pendingStroke = {
      points: [point],
      color: this.selectedColor,
      width: this.selectedWidth,
      clippedRegionId: this.strictMode ? hitRegion?.id || null : null,
      erasing,
      effectStyle,
    };
    this.scheduleRender();
    return true;
  }

  handleInputMove(points) {
    if (!this.pendingStroke) return;
    this.pendingStroke.points.push(...points);
    this.scheduleRender();
  }

  handleInputEnd(finalPoint) {
    const stroke = this.pendingStroke;
    if (!stroke) return;
    if (finalPoint) {
      const last = stroke.points[stroke.points.length - 1];
      if (!last || Math.hypot(finalPoint.x - last.x, finalPoint.y - last.y) >= 0.5) {
        stroke.points.push(finalPoint);
      }
    }
    this.pendingStroke = null;

    let command;
    if (stroke.erasing) {
      command = {
        type: CommandType.ERASE_STROKE,
        points: stroke.points,
        width: stroke.width,
        clippedRegionId: stroke.clippedRegionId,
      };
    } else if (stroke.effectStyle) {
      command = {
        type: CommandType.ADD_EFFECT_STROKE,
        points: stroke.points,
        width: stroke.width,
        clippedRegionId: stroke.clippedRegionId,
        style: stroke.effectStyle,
      };
    } else {
      command = {
        type: CommandType.ADD_STROKE,
        points: stroke.points,
        color: stroke.color,
        width: stroke.width,
        clippedRegionId: stroke.clippedRegionId,
      };
    }
    this.commit(command);
  }

  handleInputCancel() {
    if (!this.pendingStroke) return;
    this.pendingStroke = null;
    this.scheduleRender();
  }

  commit(command) {
    const transition = this.history.commitWithCheckpoint(command);
    if (transition.checkpointDeltas.length > 0 && this.compiledDrawing) {
      if (!this.checkpointCanvas) {
        this.checkpointCanvas = createCheckpointCanvas(this.compiledDrawing.definition);
      }
      applyCheckpointDeltas(
        this.checkpointCanvas,
        this.compiledDrawing,
        transition.checkpointDeltas,
      );
    }
    this.rebuildDerivedState();
    this.notifyHistory();
    this.renderNow();
    this.callbacks.onSessionChanged?.(
      transition.session,
      this.checkpointCanvas,
      transition.checkpointDeltas.length > 0,
    );
  }

  undo() {
    this.pendingStroke = null;
    this.pointerController.resetActive();
    const session = this.history.undo();
    if (!session) return false;
    this.rebuildDerivedState();
    this.notifyHistory();
    this.renderNow();
    this.callbacks.onSessionChanged?.(session, this.checkpointCanvas, false);
    return true;
  }

  redo() {
    this.pendingStroke = null;
    this.pointerController.resetActive();
    const session = this.history.redo();
    if (!session) return false;
    this.rebuildDerivedState();
    this.notifyHistory();
    this.renderNow();
    this.callbacks.onSessionChanged?.(session, this.checkpointCanvas, false);
    return true;
  }

  clearArtwork() {
    if (!this.derivedState) return false;
    const isAlreadyClean =
      this.derivedState.regionColors.size === 0 &&
      this.derivedState.regionEffects.size === 0 &&
      this.derivedState.strokes.length === 0 &&
      !this.derivedState.showCheckpoint;
    if (isAlreadyClean) return false;
    this.commit({ type: CommandType.CLEAR_PAGE });
    return true;
  }

  rebuildDerivedState() {
    if (!this.compiledDrawing) return;
    this.derivedState = deriveArtworkState(
      this.compiledDrawing,
      this.history.snapshot(),
      Boolean(this.checkpointCanvas),
    );
  }

  notifyHistory() {
    this.callbacks.onHistoryChanged?.({
      canUndo: this.history.canUndo,
      canRedo: this.history.canRedo,
    });
  }

  scheduleRender() {
    if (this.rafId !== null) return;
    this.rafId = requestAnimationFrame(() => {
      this.rafId = null;
      this.renderNow();
    });
  }

  renderNow() {
    const ctx = this.ctx;
    ctx.save();
    ctx.setTransform(this.dpr, 0, 0, this.dpr, 0, 0);
    ctx.fillStyle = PAGE_SURROUND_COLOR;
    ctx.fillRect(0, 0, this.cssWidth, this.cssHeight);

    if (this.compiledDrawing && this.derivedState && this.placement.scale > 0) {
      // Subtle paper drop shadow
      ctx.save();
      ctx.shadowColor = "rgba(41, 36, 47, 0.10)";
      ctx.shadowBlur = 18;
      ctx.shadowOffsetY = 4;
      ctx.fillStyle = "#FFFFFF";
      ctx.fillRect(
        this.placement.left,
        this.placement.top,
        this.placement.width,
        this.placement.height,
      );
      ctx.restore();

      ctx.translate(this.placement.left, this.placement.top);
      ctx.scale(this.placement.scale, this.placement.scale);
      renderCompiledDrawing(ctx, this.compiledDrawing, this.derivedState, {
        strokeLayerCanvas: this.strokeLayerCanvas,
        checkpointCanvas: this.checkpointCanvas,
        pendingStroke: this.pendingStroke,
        rasterLineArtImage: this.rasterLineArtImage,
      });
    }
    ctx.restore();
  }
}
