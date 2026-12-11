import { DEFAULT_SETTINGS } from "../model/constants.js";
import { createEmptySession } from "../model/commands.js";
import { calculateProgressSummary } from "../model/progress.js";
import { computeCheckpointDimensions, renderPreviewBlob } from "../engine/renderer.js";

const DB_NAME = "atties_coloring_book_db";
const DB_VERSION = 1;
const STORE_SESSIONS = "sessions";
const STORE_SUMMARIES = "summaries";
const STORE_PREVIEWS = "previews";
const STORE_SETTINGS = "settings";
const SETTINGS_KEY = "app_settings";

function canvasToBlob(canvas) {
  return new Promise((resolve, reject) => {
    canvas.toBlob((blob) => {
      if (blob) resolve(blob);
      else reject(new Error("Could not serialize canvas to Blob"));
    }, "image/png");
  });
}

async function blobToCanvas(blob, targetWidth, targetHeight) {
  if (!blob) return null;
  const canvas = document.createElement("canvas");
  canvas.width = targetWidth;
  canvas.height = targetHeight;
  const ctx = canvas.getContext("2d");

  if (typeof createImageBitmap === "function") {
    try {
      const bitmap = await createImageBitmap(blob);
      ctx.drawImage(bitmap, 0, 0, targetWidth, targetHeight);
      bitmap.close?.();
      return canvas;
    } catch {
      // Fallback to Image + ObjectURL below
    }
  }

  const url = URL.createObjectURL(blob);
  try {
    const img = await new Promise((resolve, reject) => {
      const el = new Image();
      el.onload = () => resolve(el);
      el.onerror = () => reject(new Error("Could not decode checkpoint image"));
      el.src = url;
    });
    ctx.drawImage(img, 0, 0, targetWidth, targetHeight);
    return canvas;
  } finally {
    URL.revokeObjectURL(url);
  }
}

function requestToPromise(request) {
  return new Promise((resolve, reject) => {
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error || new Error("IndexedDB request failed"));
  });
}

function transactionDone(tx) {
  return new Promise((resolve, reject) => {
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error || new Error("IndexedDB transaction failed"));
    tx.onabort = () => reject(tx.error || new Error("IndexedDB transaction aborted"));
  });
}

/**
 * Offline-first IndexedDB persistence for drawing sessions, checkpoint canvases,
 * catalog progress summaries, saved thumbnail previews, and parent settings.
 */
export class ProgressStorage {
  constructor(dbName = DB_NAME) {
    this.dbName = dbName;
    this.dbPromise = null;
    this.writeQueues = new Map();
    this.summaryListeners = new Set();
    this.previewUrlCache = new Map();
  }

  async open() {
    if (this.dbPromise) return this.dbPromise;
    this.dbPromise = new Promise((resolve, reject) => {
      const request = indexedDB.open(this.dbName, DB_VERSION);
      request.onupgradeneeded = () => {
        const db = request.result;
        if (!db.objectStoreNames.contains(STORE_SESSIONS)) {
          db.createObjectStore(STORE_SESSIONS, { keyPath: "drawingId" });
        }
        if (!db.objectStoreNames.contains(STORE_SUMMARIES)) {
          db.createObjectStore(STORE_SUMMARIES, { keyPath: "drawingId" });
        }
        if (!db.objectStoreNames.contains(STORE_PREVIEWS)) {
          db.createObjectStore(STORE_PREVIEWS, { keyPath: "drawingId" });
        }
        if (!db.objectStoreNames.contains(STORE_SETTINGS)) {
          db.createObjectStore(STORE_SETTINGS, { keyPath: "key" });
        }
      };
      request.onsuccess = () => resolve(request.result);
      request.onerror = () => reject(request.error || new Error("Failed to open IndexedDB"));
    });

    // Opportunistically request persistent storage so iPad Safari retains artwork
    try {
      navigator.storage?.persist?.();
    } catch {
      // Ignore unsupported environments
    }

    return this.dbPromise;
  }

  onSummaryChanged(listener) {
    this.summaryListeners.add(listener);
    return () => this.summaryListeners.delete(listener);
  }

  emitSummaryChanged(summary) {
    for (const listener of this.summaryListeners) {
      try {
        listener(summary);
      } catch {
        // Isolate listener errors
      }
    }
  }

  async loadSettings() {
    const db = await this.open();
    const tx = db.transaction(STORE_SETTINGS, "readonly");
    const record = await requestToPromise(tx.objectStore(STORE_SETTINGS).get(SETTINGS_KEY));
    if (!record) return { ...DEFAULT_SETTINGS };
    return {
      ...DEFAULT_SETTINGS,
      ...record.value,
    };
  }

  async saveSettings(settings) {
    const merged = { ...DEFAULT_SETTINGS, ...settings };
    const db = await this.open();
    const tx = db.transaction(STORE_SETTINGS, "readwrite");
    tx.objectStore(STORE_SETTINGS).put({
      key: SETTINGS_KEY,
      value: merged,
      updatedAtEpochMs: Date.now(),
    });
    await transactionDone(tx);
    return merged;
  }

  async loadAllSummaries() {
    const db = await this.open();
    const tx = db.transaction(STORE_SUMMARIES, "readonly");
    const list = await requestToPromise(tx.objectStore(STORE_SUMMARIES).getAll());
    const map = new Map();
    for (const summary of list || []) {
      map.set(summary.drawingId, summary);
    }
    return map;
  }

  async loadDrawingProgress(definition) {
    const db = await this.open();
    const tx = db.transaction(STORE_SESSIONS, "readonly");
    const record = await requestToPromise(tx.objectStore(STORE_SESSIONS).get(definition.id));
    if (!record) {
      return {
        session: createEmptySession(),
        checkpointCanvas: null,
      };
    }

    let checkpointCanvas = null;
    if (record.checkpointBlob) {
      const dims = computeCheckpointDimensions(definition.viewBox);
      checkpointCanvas = await blobToCanvas(record.checkpointBlob, dims.width, dims.height);
    }

    return {
      session: record.session || createEmptySession(),
      checkpointCanvas,
    };
  }

  /**
   * Queues durable save of session + optional checkpoint + summary + preview thumbnail.
   * Writes for a given drawing are serialized to preserve monotonic revisions.
   */
  saveDrawingProgress({
    definition,
    compiledDrawing,
    session,
    checkpointCanvas = null,
    rasterLineArtImage = null,
  }) {
    const drawingId = definition.id;
    const prev = this.writeQueues.get(drawingId) || Promise.resolve();

    const task = prev
      .catch(() => {})
      .then(async () => {
        const now = Date.now();
        const summary = calculateProgressSummary(definition, session, now);
        const checkpointBlob =
          checkpointCanvas && (session.checkpoint?.revision || 0) > 0
            ? await canvasToBlob(checkpointCanvas)
            : null;

        let previewBlob = null;
        if (compiledDrawing) {
          try {
            previewBlob = await renderPreviewBlob(
              compiledDrawing,
              session,
              checkpointCanvas,
              rasterLineArtImage,
            );
          } catch {
            previewBlob = null;
          }
        }

        const db = await this.open();
        const tx = db.transaction(
          [STORE_SESSIONS, STORE_SUMMARIES, STORE_PREVIEWS],
          "readwrite",
        );
        tx.objectStore(STORE_SESSIONS).put({
          drawingId,
          session,
          checkpointBlob,
          updatedAtEpochMs: now,
        });
        tx.objectStore(STORE_SUMMARIES).put(summary);
        if (previewBlob) {
          tx.objectStore(STORE_PREVIEWS).put({
            drawingId,
            revision: summary.revision,
            updatedAtEpochMs: now,
            blob: previewBlob,
          });
        }
        await transactionDone(tx);

        if (previewBlob) {
          this.updatePreviewUrlCache(drawingId, previewBlob);
        }
        this.emitSummaryChanged(summary);
        return summary;
      });

    this.writeQueues.set(drawingId, task);
    return task;
  }

  updatePreviewUrlCache(drawingId, blob) {
    const existing = this.previewUrlCache.get(drawingId);
    if (existing) {
      URL.revokeObjectURL(existing);
    }
    const url = URL.createObjectURL(blob);
    this.previewUrlCache.set(drawingId, url);
    return url;
  }

  async loadPreviewUrl(drawingId) {
    if (this.previewUrlCache.has(drawingId)) {
      return this.previewUrlCache.get(drawingId);
    }
    const db = await this.open();
    const tx = db.transaction(STORE_PREVIEWS, "readonly");
    const record = await requestToPromise(tx.objectStore(STORE_PREVIEWS).get(drawingId));
    if (!record?.blob) return null;
    return this.updatePreviewUrlCache(drawingId, record.blob);
  }
}
