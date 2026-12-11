import { PAGE_BACKGROUND_REGION_ID } from "./constants.js";

/**
 * Normalizes a hex color string to uppercase #RRGGBB.
 */
export function normalizeHexColor(hex, fallback = "#FFFFFF") {
  if (typeof hex !== "string") return fallback;
  const trimmed = hex.trim();
  if (/^#[0-9a-fA-F]{6}$/.test(trimmed)) {
    return trimmed.toUpperCase();
  }
  if (/^#[0-9a-fA-F]{8}$/.test(trimmed)) {
    // Drop alpha prefix (#AARRGGBB -> #RRGGBB) if encountered
    return ("#" + trimmed.slice(3)).toUpperCase();
  }
  if (/^#[0-9a-fA-F]{3}$/.test(trimmed)) {
    const r = trimmed[1];
    const g = trimmed[2];
    const b = trimmed[3];
    return `#${r}${r}${g}${g}${b}${b}`.toUpperCase();
  }
  return fallback;
}

/**
 * Computes an accurate bounding box { left, top, right, bottom, width, height }
 * for an SVG path data string. Handles M/m, L/l, H/h, V/v, Q/q, T/t, C/c, S/s, A/a, Z/z.
 */
export function computeSvgPathBounds(pathData) {
  let minX = Infinity;
  let minY = Infinity;
  let maxX = -Infinity;
  let maxY = -Infinity;

  const include = (x, y) => {
    if (!Number.isFinite(x) || !Number.isFinite(y)) return;
    if (x < minX) minX = x;
    if (y < minY) minY = y;
    if (x > maxX) maxX = x;
    if (y > maxY) maxY = y;
  };

  // Evaluate quadratic Bezier extrema + endpoints
  const includeQuadratic = (x0, y0, cx, cy, x1, y1) => {
    include(x0, y0);
    include(x1, y1);
    const txDen = x0 - 2 * cx + x1;
    if (Math.abs(txDen) > 1e-9) {
      const t = (x0 - cx) / txDen;
      if (t > 0 && t < 1) {
        const mt = 1 - t;
        include(mt * mt * x0 + 2 * mt * t * cx + t * t * x1, mt * mt * y0 + 2 * mt * t * cy + t * t * y1);
      }
    }
    const tyDen = y0 - 2 * cy + y1;
    if (Math.abs(tyDen) > 1e-9) {
      const t = (y0 - cy) / tyDen;
      if (t > 0 && t < 1) {
        const mt = 1 - t;
        include(mt * mt * x0 + 2 * mt * t * cx + t * t * x1, mt * mt * y0 + 2 * mt * t * cy + t * t * y1);
      }
    }
  };

  // Evaluate cubic Bezier extrema + endpoints
  const includeCubic = (x0, y0, c1x, c1y, c2x, c2y, x1, y1) => {
    include(x0, y0);
    include(x1, y1);
    const evalAxis = (p0, p1, p2, p3, t) => {
      const mt = 1 - t;
      return mt * mt * mt * p0 + 3 * mt * mt * t * p1 + 3 * mt * t * t * p2 + t * t * t * p3;
    };
    const solveExtrema = (p0, p1, p2, p3) => {
      const a = 3 * (-p0 + 3 * p1 - 3 * p2 + p3);
      const b = 6 * (p0 - 2 * p1 + p2);
      const c = 3 * (p1 - p0);
      const roots = [];
      if (Math.abs(a) < 1e-9) {
        if (Math.abs(b) > 1e-9) roots.push(-c / b);
      } else {
        const disc = b * b - 4 * a * c;
        if (disc >= 0) {
          const sq = Math.sqrt(disc);
          roots.push((-b + sq) / (2 * a), (-b - sq) / (2 * a));
        }
      }
      return roots.filter((t) => t > 0 && t < 1);
    };
    for (const t of [...solveExtrema(x0, c1x, c2x, x1), ...solveExtrema(y0, c1y, c2y, y1)]) {
      include(evalAxis(x0, c1x, c2x, x1, t), evalAxis(y0, c1y, c2y, y1, t));
    }
  };

  const tokens = pathData.match(/[a-zA-Z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?/g);
  if (!tokens) {
    return { left: 0, top: 0, right: 0, bottom: 0, width: 0, height: 0 };
  }

  let i = 0;
  let cmd = "";
  let cx = 0;
  let cy = 0;
  let startX = 0;
  let startY = 0;
  let lastCtrlX = 0;
  let lastCtrlY = 0;
  let prevCmd = "";

  const nextNum = () => Number(tokens[i++]);
  const isNum = () => i < tokens.length && !/^[a-zA-Z]$/.test(tokens[i]);

  while (i < tokens.length) {
    if (/^[a-zA-Z]$/.test(tokens[i])) {
      cmd = tokens[i++];
    } else if (!cmd) {
      break;
    }

    const rel = cmd === cmd.toLowerCase();
    const upper = cmd.toUpperCase();

    if (upper === "Z") {
      cx = startX;
      cy = startY;
      prevCmd = upper;
      cmd = "";
      continue;
    }

    if (upper === "M") {
      const x = nextNum() + (rel ? cx : 0);
      const y = nextNum() + (rel ? cy : 0);
      cx = x;
      cy = y;
      startX = x;
      startY = y;
      include(x, y);
      prevCmd = upper;
      // Subsequent coordinate pairs after M/m are treated as L/l
      cmd = rel ? "l" : "L";
      continue;
    }

    if (upper === "L") {
      while (isNum()) {
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        include(cx, cy);
        include(x, y);
        cx = x;
        cy = y;
      }
      prevCmd = upper;
      continue;
    }

    if (upper === "H") {
      while (isNum()) {
        const x = nextNum() + (rel ? cx : 0);
        include(cx, cy);
        include(x, cy);
        cx = x;
      }
      prevCmd = upper;
      continue;
    }

    if (upper === "V") {
      while (isNum()) {
        const y = nextNum() + (rel ? cy : 0);
        include(cx, cy);
        include(cx, y);
        cy = y;
      }
      prevCmd = upper;
      continue;
    }

    if (upper === "Q") {
      while (isNum()) {
        const qx = nextNum() + (rel ? cx : 0);
        const qy = nextNum() + (rel ? cy : 0);
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        includeQuadratic(cx, cy, qx, qy, x, y);
        lastCtrlX = qx;
        lastCtrlY = qy;
        cx = x;
        cy = y;
        prevCmd = upper;
      }
      continue;
    }

    if (upper === "T") {
      while (isNum()) {
        const qx = prevCmd === "Q" || prevCmd === "T" ? 2 * cx - lastCtrlX : cx;
        const qy = prevCmd === "Q" || prevCmd === "T" ? 2 * cy - lastCtrlY : cy;
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        includeQuadratic(cx, cy, qx, qy, x, y);
        lastCtrlX = qx;
        lastCtrlY = qy;
        cx = x;
        cy = y;
        prevCmd = upper;
      }
      continue;
    }

    if (upper === "C") {
      while (isNum()) {
        const x1 = nextNum() + (rel ? cx : 0);
        const y1 = nextNum() + (rel ? cy : 0);
        const x2 = nextNum() + (rel ? cx : 0);
        const y2 = nextNum() + (rel ? cy : 0);
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        includeCubic(cx, cy, x1, y1, x2, y2, x, y);
        lastCtrlX = x2;
        lastCtrlY = y2;
        cx = x;
        cy = y;
        prevCmd = upper;
      }
      continue;
    }

    if (upper === "S") {
      while (isNum()) {
        const x1 = prevCmd === "C" || prevCmd === "S" ? 2 * cx - lastCtrlX : cx;
        const y1 = prevCmd === "C" || prevCmd === "S" ? 2 * cy - lastCtrlY : cy;
        const x2 = nextNum() + (rel ? cx : 0);
        const y2 = nextNum() + (rel ? cy : 0);
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        includeCubic(cx, cy, x1, y1, x2, y2, x, y);
        lastCtrlX = x2;
        lastCtrlY = y2;
        cx = x;
        cy = y;
        prevCmd = upper;
      }
      continue;
    }

    if (upper === "A") {
      while (isNum()) {
        const rx = Math.abs(nextNum());
        const ry = Math.abs(nextNum());
        nextNum(); // rotation
        nextNum(); // largeArcFlag
        nextNum(); // sweepFlag
        const x = nextNum() + (rel ? cx : 0);
        const y = nextNum() + (rel ? cy : 0);
        include(cx, cy);
        include(x, y);
        // Conservative arc bounds fallback
        const midX = (cx + x) / 2;
        const midY = (cy + y) / 2;
        include(midX - rx, midY - ry);
        include(midX + rx, midY + ry);
        cx = x;
        cy = y;
        prevCmd = upper;
      }
      continue;
    }

    // Unknown command safeguard
    break;
  }

  if (!Number.isFinite(minX)) {
    return { left: 0, top: 0, right: 0, bottom: 0, width: 0, height: 0 };
  }

  return {
    left: minX,
    top: minY,
    right: maxX,
    bottom: maxY,
    width: Math.max(0, maxX - minX),
    height: Math.max(0, maxY - minY),
  };
}

/**
 * Parses and normalizes a raw drawing JSON definition, prepending the
 * colorable page background region (matching Android's withColorableBackground).
 */
export function parseDrawingDefinition(raw) {
  if (!raw || typeof raw !== "object") {
    throw new Error("Invalid drawing JSON");
  }
  const viewBox = {
    width: Number(raw.viewBox?.width) || 2048,
    height: Number(raw.viewBox?.height) || 1536,
  };

  const baseRegions = (raw.regions || []).map((region) => {
    if (region.id === PAGE_BACKGROUND_REGION_ID) {
      throw new Error(`${PAGE_BACKGROUND_REGION_ID} is reserved for the page background`);
    }
    return {
      id: String(region.id),
      pathData: String(region.path),
      defaultColor: normalizeHexColor(region.defaultColor, "#FFFDF8"),
      isBackground: false,
      bounds: computeSvgPathBounds(String(region.path)),
    };
  });

  const backgroundPath = `M 0 0 H ${viewBox.width} V ${viewBox.height} H 0 Z`;
  const backgroundRegion = {
    id: PAGE_BACKGROUND_REGION_ID,
    pathData: backgroundPath,
    defaultColor: "#FFFFFF",
    isBackground: true,
    bounds: {
      left: 0,
      top: 0,
      right: viewBox.width,
      bottom: viewBox.height,
      width: viewBox.width,
      height: viewBox.height,
    },
  };

  const rasterLineArt = raw.lineArt
    ? {
        assetPath: String(raw.lineArt.asset),
        width: Number(raw.lineArt.width) || viewBox.width,
        height: Number(raw.lineArt.height) || viewBox.height,
        blendMode: String(raw.lineArt.blendMode || "multiply"),
      }
    : null;

  return {
    id: String(raw.id),
    title: String(raw.title),
    contentVersion: Number(raw.contentVersion) || 1,
    viewBox,
    regions: [backgroundRegion, ...baseRegions],
    outlinePaths: Array.isArray(raw.outlines) ? raw.outlines.map(String) : [],
    rasterLineArt,
  };
}
