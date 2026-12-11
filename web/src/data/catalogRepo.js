import { parseDrawingDefinition } from "../model/drawing.js";

/**
 * Loads catalog.json and lazily fetches/caches drawing JSON definitions
 * and optional raster line-art overlays.
 */
export class CatalogRepository {
  constructor(baseUrl = "./assets") {
    this.baseUrl = baseUrl.replace(/\/$/, "");
    this.catalog = null;
    this.entriesById = new Map();
    this.drawingCache = new Map();
    this.drawingPromises = new Map();
    this.rasterImageCache = new Map();
  }

  async loadCatalog() {
    if (this.catalog) return this.catalog;
    const response = await fetch(`${this.baseUrl}/catalog/catalog.json`, { cache: "no-cache" });
    if (!response.ok) {
      throw new Error(`Failed to load catalog (${response.status})`);
    }
    const raw = await response.json();
    const entries = (raw.drawings || []).map((entry) => ({
      id: String(entry.id),
      title: String(entry.title),
      category: String(entry.category),
      asset: String(entry.asset),
    }));
    this.entriesById = new Map(entries.map((e) => [e.id, e]));
    this.catalog = { entries };
    return this.catalog;
  }

  getEntry(drawingId) {
    return this.entriesById.get(drawingId) || null;
  }

  getCachedDrawing(drawingId) {
    return this.drawingCache.get(drawingId) || null;
  }

  async loadDrawing(drawingId) {
    if (this.drawingCache.has(drawingId)) {
      return this.drawingCache.get(drawingId);
    }
    if (this.drawingPromises.has(drawingId)) {
      return this.drawingPromises.get(drawingId);
    }
    const entry = this.entriesById.get(drawingId);
    if (!entry) {
      throw new Error(`Unknown drawing: ${drawingId}`);
    }

    const promise = (async () => {
      const response = await fetch(`${this.baseUrl}/${entry.asset}`);
      if (!response.ok) {
        throw new Error(`Failed to load drawing ${drawingId} (${response.status})`);
      }
      const raw = await response.json();
      const definition = parseDrawingDefinition(raw);
      this.drawingCache.set(drawingId, definition);
      return definition;
    })();

    this.drawingPromises.set(drawingId, promise);
    try {
      return await promise;
    } finally {
      this.drawingPromises.delete(drawingId);
    }
  }

  /**
   * Loads an optional raster line-art PNG image for drawings with `rasterLineArt`.
   */
  async loadRasterLineArt(definition) {
    if (!definition.rasterLineArt) return null;
    const assetPath = definition.rasterLineArt.assetPath;
    if (this.rasterImageCache.has(assetPath)) {
      return this.rasterImageCache.get(assetPath);
    }
    const url = `${this.baseUrl}/${assetPath}`;
    const img = await new Promise((resolve, reject) => {
      const image = new Image();
      image.decoding = "async";
      image.onload = () => resolve(image);
      image.onerror = () => reject(new Error(`Failed to load raster line art: ${assetPath}`));
      image.src = url;
    });
    this.rasterImageCache.set(assetPath, img);
    return img;
  }
}
