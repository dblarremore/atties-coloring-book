export const APP_TITLE = "Attie's Coloring Book";
export const PAGE_BACKGROUND_REGION_ID = "page_background";
export const MAX_UNDOABLE_ACTIONS = 30;
export const PARENT_HOLD_DURATION_MS = 3000;

export const DrawingTool = Object.freeze({
  BRUSH: "brush",
  FILL: "fill",
  ERASER: "eraser",
});

export const DrawingEffect = Object.freeze({
  SOLID: "solid",
  LINEAR_GRADIENT: "linear_gradient",
  RADIAL_GRADIENT: "radial_gradient",
  SPARKLE: "sparkle",
});

export const BrushWidth = Object.freeze({
  THIN: 18,
  MEDIUM: 36,
  THICK: 64,
});

export const BRUSH_WIDTH_OPTIONS = Object.freeze([
  { id: "thin", label: "Thin", width: BrushWidth.THIN },
  { id: "medium", label: "Medium", width: BrushWidth.MEDIUM },
  { id: "thick", label: "Thick", width: BrushWidth.THICK },
]);

export const EFFECT_OPTIONS = Object.freeze([
  { id: DrawingEffect.SOLID, label: "Solid" },
  { id: DrawingEffect.LINEAR_GRADIENT, label: "Linear" },
  { id: DrawingEffect.RADIAL_GRADIENT, label: "Radial" },
  { id: DrawingEffect.SPARKLE, label: "Sparkles" },
]);

export const TOOL_OPTIONS = Object.freeze([
  { id: DrawingTool.BRUSH, label: "Brush" },
  { id: DrawingTool.FILL, label: "Fill" },
  { id: DrawingTool.ERASER, label: "Eraser" },
]);

export const PALETTE = Object.freeze([
  { name: "Red", hex: "#FF4D5A" },
  { name: "Orange", hex: "#FF8A3D" },
  { name: "Yellow", hex: "#FFD447" },
  { name: "Lime", hex: "#A6D94A" },
  { name: "Green", hex: "#44C767" },
  { name: "Teal", hex: "#21B7A8" },
  { name: "Blue", hex: "#3C8DFF" },
  { name: "Purple", hex: "#9B5DE5" },
  { name: "Pink", hex: "#FF78B5" },
  { name: "Brown", hex: "#9A6545" },
  { name: "Black", hex: "#29242F" },
  { name: "White", hex: "#FFFFFF" },
]);

export const OUTLINE_WIDTH = 14;
export const DETAIL_OUTLINE_WIDTH = 11;
export const LINE_COLOR = "#2D2A32";
export const PAPER_COLOR = "#FFFFFF";
export const PAGE_SURROUND_COLOR = "#FFF8EF";
export const SPARKLE_COLOR = "#FFFAD2";
export const CHECKPOINT_MAX_LONG_EDGE = 1600;
export const PREVIEW_WIDTH = 512;
export const PREVIEW_HEIGHT = 384;

export const DEFAULT_SETTINGS = Object.freeze({
  strictMode: true,
  pencilOnly: false,
  pressureSensitivity: true,
  defaultTool: DrawingTool.BRUSH,
  defaultEffect: DrawingEffect.SOLID,
});
