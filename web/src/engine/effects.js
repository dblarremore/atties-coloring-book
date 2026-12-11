import { DrawingEffect, SPARKLE_COLOR } from "../model/constants.js";

const MASK_64 = (1n << 64n) - 1n;
const NON_ZERO_SEED = BigInt.asUintN(64, -7046029254386353131n);
const EFFECT_SEED_OFFSET = BigInt.asUintN(64, -3750763034362895579n);
const EFFECT_SEED_PRIME = 1099511628211n;

const RADIAL_CENTER_VARIATION = 0.22;
const FILL_SPARKLE_COUNT = 54;
const MAX_STROKE_SPARKLES = 32;
const MIN_FILL_SPARKLE_RADIUS = 5;
const FILL_SPARKLE_RADIUS_RANGE = 8;

/**
 * Deterministic 64-bit xorshift PRNG matching Android's StableEffectRandom.
 */
export class StableEffectRandom {
  constructor(seed) {
    const parsed = typeof seed === "bigint" ? BigInt.asUintN(64, seed) : BigInt.asUintN(64, BigInt(seed || 0));
    this.state = parsed === 0n ? NON_ZERO_SEED : parsed;
  }

  nextFloat() {
    let value = this.state;
    value = (value ^ ((value << 13n) & MASK_64)) & MASK_64;
    value = (value ^ (value >> 7n)) & MASK_64;
    value = (value ^ ((value << 17n) & MASK_64)) & MASK_64;
    this.state = value;
    const upper24 = Number((value >> 40n) & 0xffffffn);
    return upper24 / 0x1000000;
  }

  nextInt(bound) {
    if (bound <= 0) {
      throw new Error("bound must be positive");
    }
    return Math.min(bound - 1, Math.max(0, Math.floor(this.nextFloat() * bound)));
  }
}

/**
 * Computes a deterministic 64-bit FNV-1a style seed string for gradients & sparkles.
 */
export function computeEffectSeed({ drawingId, scope = "", colorHex, effect, revision = 0, point = null }) {
  let seed = EFFECT_SEED_OFFSET;
  const label = `${drawingId}:${scope}:${colorHex}:${effect}`;
  for (let i = 0; i < label.length; i += 1) {
    seed = ((seed ^ BigInt(label.charCodeAt(i))) * EFFECT_SEED_PRIME) & MASK_64;
  }
  if (point) {
    seed = ((seed ^ BigInt(Math.trunc(revision))) * EFFECT_SEED_PRIME) & MASK_64;
    seed = ((seed ^ BigInt(Math.round(point.x * 100))) * EFFECT_SEED_PRIME) & MASK_64;
    seed = ((seed ^ BigInt(Math.round(point.y * 100))) * EFFECT_SEED_PRIME) & MASK_64;
  }
  return seed.toString();
}

export function hexToRgb(hex) {
  const clean = hex.replace("#", "");
  const num = parseInt(clean, 16);
  return {
    r: (num >> 16) & 255,
    g: (num >> 8) & 255,
    b: num & 255,
  };
}

export function rgbToHex(r, g, b) {
  const toByte = (v) => Math.max(0, Math.min(255, Math.floor(v))).toString(16).padStart(2, "0");
  return `#${toByte(r)}${toByte(g)}${toByte(b)}`.toUpperCase();
}

export function lightenHex(hex, amount) {
  const { r, g, b } = hexToRgb(hex);
  return rgbToHex(r + (255 - r) * amount, g + (255 - g) * amount, b + (255 - b) * amount);
}

export function createArtworkEffectStyle(effect, primaryColor, seed) {
  switch (effect) {
    case DrawingEffect.SOLID:
      return null;
    case DrawingEffect.LINEAR_GRADIENT:
      return {
        type: DrawingEffect.LINEAR_GRADIENT,
        primaryColor,
        secondaryColor: lightenHex(primaryColor, 0.62),
        seed: String(seed),
      };
    case DrawingEffect.RADIAL_GRADIENT:
      return {
        type: DrawingEffect.RADIAL_GRADIENT,
        primaryColor,
        secondaryColor: lightenHex(primaryColor, 0.72),
        seed: String(seed),
      };
    case DrawingEffect.SPARKLE:
      return {
        type: DrawingEffect.SPARKLE,
        primaryColor,
        secondaryColor: SPARKLE_COLOR,
        seed: String(seed),
      };
    default:
      return null;
  }
}

export function calculateRadialGradientGeometry(bounds, seed) {
  const { left, top, right, bottom } = bounds;
  if (![left, top, right, bottom].every(Number.isFinite) || right < left || bottom < top) {
    throw new Error("Invalid bounds for radial gradient");
  }
  const width = right - left;
  const height = bottom - top;
  const random = new StableEffectRandom(seed);
  const centerX = (left + right) / 2 + (random.nextFloat() - 0.5) * width * RADIAL_CENTER_VARIATION;
  const centerY = (top + bottom) / 2 + (random.nextFloat() - 0.5) * height * RADIAL_CENTER_VARIATION;
  const horizontalRadius = Math.max(centerX - left, right - centerX);
  const verticalRadius = Math.max(centerY - top, bottom - centerY);
  return {
    centerX,
    centerY,
    radius: Math.max(1, Math.hypot(horizontalRadius, verticalRadius)),
  };
}

export function computePointsBounds(points, padding = 0) {
  if (!points || points.length === 0) {
    return { left: 0, top: 0, right: 1, bottom: 1, width: 1, height: 1 };
  }
  let left = points[0].x;
  let top = points[0].y;
  let right = left;
  let bottom = top;
  for (let i = 1; i < points.length; i += 1) {
    const pt = points[i];
    if (pt.x < left) left = pt.x;
    if (pt.y < top) top = pt.y;
    if (pt.x > right) right = pt.x;
    if (pt.y > bottom) bottom = pt.y;
  }
  const pad = Math.max(0, padding);
  const l = left - pad;
  const t = top - pad;
  const r = right + pad;
  const b = bottom + pad;
  return { left: l, top: t, right: r, bottom: b, width: r - l, height: b - t };
}

export function createCanvasEffectStyle(ctx, bounds, style) {
  if (!style) return "#000000";
  if (style.type === DrawingEffect.LINEAR_GRADIENT) {
    const x1 = Math.max(bounds.left + 1, bounds.right);
    const y1 = Math.max(bounds.top + 1, bounds.bottom);
    const grad = ctx.createLinearGradient(bounds.left, bounds.top, x1, y1);
    grad.addColorStop(0, style.primaryColor);
    grad.addColorStop(1, style.secondaryColor);
    return grad;
  }
  if (style.type === DrawingEffect.RADIAL_GRADIENT) {
    const geom = calculateRadialGradientGeometry(bounds, style.seed);
    const grad = ctx.createRadialGradient(geom.centerX, geom.centerY, 0, geom.centerX, geom.centerY, geom.radius);
    grad.addColorStop(0, style.secondaryColor);
    grad.addColorStop(1, style.primaryColor);
    return grad;
  }
  return style.primaryColor;
}

export function generateFillSparkles(bounds, style) {
  if (!style || style.type !== DrawingEffect.SPARKLE) return [];
  if (bounds.width <= 0 || bounds.height <= 0) return [];
  const random = new StableEffectRandom(style.seed);
  const sparkles = [];
  for (let i = 0; i < FILL_SPARKLE_COUNT; i += 1) {
    const x = bounds.left + random.nextFloat() * bounds.width;
    const y = bounds.top + random.nextFloat() * bounds.height;
    const radius = MIN_FILL_SPARKLE_RADIUS + random.nextFloat() * FILL_SPARKLE_RADIUS_RANGE;
    sparkles.push({ x, y, radius });
  }
  return sparkles;
}

export function generateStrokeSparkles(points, width, style) {
  if (!style || style.type !== DrawingEffect.SPARKLE || !points || points.length === 0) return [];
  const random = new StableEffectRandom(style.seed);
  const targetCount = Math.min(MAX_STROKE_SPARKLES, Math.max(1, Math.floor(points.length / 2)));
  const stride = Math.max(1, Math.floor((points.length + targetCount - 1) / targetCount));
  let index = random.nextInt(stride);
  const sparkles = [];
  while (index < points.length) {
    const pt = points[index];
    const jitter = (random.nextFloat() - 0.5) * width * 0.45;
    const radius = Math.max(2, width * (0.1 + random.nextFloat() * 0.08));
    sparkles.push({ x: pt.x + jitter, y: pt.y - jitter, radius });
    index += stride;
  }
  return sparkles;
}

function drawSparkleStar(ctx, x, y, radius, color) {
  ctx.strokeStyle = color;
  ctx.fillStyle = color;
  ctx.lineCap = "round";
  ctx.lineWidth = Math.max(1, radius * 0.28);

  ctx.beginPath();
  ctx.moveTo(x - radius, y);
  ctx.lineTo(x + radius, y);
  ctx.moveTo(x, y - radius);
  ctx.lineTo(x, y + radius);
  const diag = radius * 0.58;
  ctx.moveTo(x - diag, y - diag);
  ctx.lineTo(x + diag, y + diag);
  ctx.moveTo(x - diag, y + diag);
  ctx.lineTo(x + diag, y - diag);
  ctx.stroke();

  ctx.beginPath();
  ctx.arc(x, y, Math.max(1, radius * 0.22), 0, Math.PI * 2);
  ctx.fill();
}

export function drawFillSparkles(ctx, path2d, bounds, style) {
  if (!style || style.type !== DrawingEffect.SPARKLE) return;
  const sparkles = generateFillSparkles(bounds, style);
  if (sparkles.length === 0) return;

  ctx.save();
  ctx.clip(path2d);
  for (const s of sparkles) {
    drawSparkleStar(ctx, s.x, s.y, s.radius, style.secondaryColor);
  }
  ctx.restore();
}

export function drawStrokeSparkles(ctx, points, width, style) {
  if (!style || style.type !== DrawingEffect.SPARKLE) return;
  const sparkles = generateStrokeSparkles(points, width, style);
  if (sparkles.length === 0) return;

  ctx.save();
  for (const s of sparkles) {
    drawSparkleStar(ctx, s.x, s.y, s.radius, style.secondaryColor);
  }
  ctx.restore();
}

export function areEffectStylesEqual(a, b) {
  if (a === b) return true;
  if (!a || !b) return false;
  return (
    a.type === b.type &&
    a.primaryColor === b.primaryColor &&
    a.secondaryColor === b.secondaryColor &&
    String(a.seed) === String(b.seed)
  );
}
