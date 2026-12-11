import { APP_TITLE, DEFAULT_SETTINGS } from "./model/constants.js";
import { CatalogRepository } from "./data/catalogRepo.js";
import { ProgressStorage } from "./data/storage.js";
import { renderExportPngBlob } from "./engine/renderer.js";
import { renderCatalogView } from "./ui/catalogView.js";
import { renderWorkspaceView } from "./ui/workspaceView.js";
import {
  openClearConfirmationModal,
  openParentChallengeModal,
} from "./ui/parentGateUI.js";
import { renderParentSettingsView } from "./ui/parentSettingsView.js";

function toSafeFileName(title) {
  const safe = String(title || "coloring-page")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, 80);
  return safe || "coloring-page";
}

class ColoringBookApp {
  constructor(rootEl) {
    this.rootEl = rootEl;
    this.catalogRepo = new CatalogRepository("./assets");
    this.storage = new ProgressStorage();

    this.catalog = null;
    this.summaries = new Map();
    this.settings = { ...DEFAULT_SETTINGS };
    this.selectedCategory = "All";
    this.selectedDrawingId = null;
    this.activeWorkspace = null;
    this.cleanupCatalog = null;
    this.offlineStatus = {
      ready: false,
      label: "Caching offline…",
    };

    // Expose clean test/debug hook on window for automated verification
    window.__ATTIE_APP__ = this;
  }

  async init() {
    document.title = APP_TITLE;
    this.registerServiceWorker();

    try {
      const [catalog, summaries, settings] = await Promise.all([
        this.catalogRepo.loadCatalog(),
        this.storage.loadAllSummaries(),
        this.storage.loadSettings(),
      ]);
      this.catalog = catalog;
      this.summaries = summaries;
      this.settings = settings;

      this.storage.onSummaryChanged((summary) => {
        this.summaries.set(summary.drawingId, summary);
      });

      this.showCatalog();
    } catch (err) {
      this.renderError(err);
    }
  }

  registerServiceWorker() {
    if (!("serviceWorker" in navigator)) {
      this.offlineStatus = { ready: false, label: "Browser mode" };
      return;
    }

    const markReady = () => {
      this.offlineStatus = { ready: true, label: "✈️ Ready offline" };
      this.updateOfflineBadge();
    };

    const hadController = Boolean(navigator.serviceWorker.controller);
    let reloadedForUpdate = false;
    navigator.serviceWorker.addEventListener("controllerchange", () => {
      if (hadController && !reloadedForUpdate) {
        reloadedForUpdate = true;
        window.location.reload();
      }
    });

    navigator.serviceWorker
      .register("./sw.js", { scope: "./" })
      .then((reg) => {
        if (reg.active && navigator.serviceWorker.controller) {
          markReady();
        }
        reg.addEventListener("updatefound", () => {
          const installing = reg.installing;
          if (!installing) return;
          installing.addEventListener("statechange", () => {
            if (installing.state === "activated") {
              markReady();
            }
          });
        });
        return navigator.serviceWorker.ready;
      })
      .then(() => {
        markReady();
      })
      .catch(() => {
        this.offlineStatus = { ready: false, label: "Online only" };
        this.updateOfflineBadge();
      });
  }

  updateOfflineBadge() {
    const pill = this.rootEl.querySelector('[data-testid="offline-pill"]');
    if (pill) {
      pill.textContent = this.offlineStatus.label;
      pill.classList.toggle("is-ready", this.offlineStatus.ready);
    }
  }

  showCatalog() {
    this.teardownCurrentView();
    this.selectedDrawingId = null;
    this.cleanupCatalog = renderCatalogView({
      container: this.rootEl,
      catalog: this.catalog,
      summaries: this.summaries,
      selectedCategory: this.selectedCategory,
      offlineStatus: this.offlineStatus,
      catalogRepo: this.catalogRepo,
      storage: this.storage,
      onCategoryChange: (cat) => {
        this.selectedCategory = cat;
        this.showCatalog();
      },
      onSelectDrawing: (entry) => this.openDrawing(entry.id),
      onParentRequested: () => this.promptParentGate("settings"),
    });
  }

  async openDrawing(drawingId) {
    this.teardownCurrentView();
    this.selectedDrawingId = drawingId;

    this.rootEl.innerHTML = `<div class="screen loading-screen"><div class="loading-spinner"></div><p>Opening your picture…</p></div>`;

    try {
      const definition = await this.catalogRepo.loadDrawing(drawingId);
      const [progress, rasterLineArtImage] = await Promise.all([
        this.storage.loadDrawingProgress(definition),
        this.catalogRepo.loadRasterLineArt(definition),
      ]);

      // Guard against rapid back navigation while loading
      if (this.selectedDrawingId !== drawingId) return;

      this.activeWorkspace = renderWorkspaceView({
        container: this.rootEl,
        definition,
        initialSession: progress.session,
        initialCheckpointCanvas: progress.checkpointCanvas,
        rasterLineArtImage,
        settings: this.settings,
        onBack: () => this.showCatalog(),
        onParentRequested: () => this.promptParentGate("settings"),
        onClearRequested: () => this.promptParentGate("clear"),
        onSessionPersist: (payload) => this.storage.saveDrawingProgress(payload),
      });
    } catch (err) {
      this.renderError(err);
    }
  }

  promptParentGate(action) {
    openParentChallengeModal({
      onPassed: () => {
        if (action === "settings") {
          this.openSettings();
        } else if (action === "clear") {
          this.promptClearConfirmation();
        }
      },
    });
  }

  promptClearConfirmation() {
    if (!this.activeWorkspace || !this.selectedDrawingId) return;
    const entry = this.catalogRepo.getEntry(this.selectedDrawingId);
    openClearConfirmationModal({
      drawingTitle: entry?.title || "this picture",
      onConfirm: () => {
        this.activeWorkspace?.clearArtwork();
      },
    });
  }

  openSettings() {
    const entry = this.selectedDrawingId
      ? this.catalogRepo.getEntry(this.selectedDrawingId)
      : null;

    renderParentSettingsView({
      container: document.body,
      settings: this.settings,
      currentDrawingTitle: entry?.title || null,
      offlineStatus: this.offlineStatus,
      onUpdateSettings: async (nextSettings) => {
        this.settings = await this.storage.saveSettings(nextSettings);
        this.activeWorkspace?.applySettings(this.settings);
      },
      onExportPng: async () => {
        if (!this.activeWorkspace || !entry) {
          throw new Error("No active drawing to export.");
        }
        const controller = this.activeWorkspace.controller;
        const compiled = controller.getCompiledDrawing();
        const session = controller.getSession();
        const checkpointCanvas = controller.getCheckpointCanvas();
        const result = await renderExportPngBlob(
          compiled,
          session,
          checkpointCanvas,
          controller.rasterLineArtImage,
        );
        const filename = `${toSafeFileName(entry.title)}.png`;
        await this.downloadOrSharePng(result.blob, filename, entry.title);
        return result;
      },
      onBack: () => {},
    });
  }

  async downloadOrSharePng(blob, filename, title) {
    // Prefer native iPadOS Share Sheet when available for Files/Photos saving
    if (typeof navigator.canShare === "function" && typeof File === "function") {
      try {
        const file = new File([blob], filename, { type: "image/png" });
        if (navigator.canShare({ files: [file] })) {
          await navigator.share({ files: [file], title });
          return;
        }
      } catch (err) {
        if (err?.name === "AbortError") return;
        // Fall through to standard download link
      }
    }

    const url = URL.createObjectURL(blob);
    const a = document.createElement("a");
    a.href = url;
    a.download = filename;
    document.body.append(a);
    a.click();
    a.remove();
    setTimeout(() => URL.revokeObjectURL(url), 5000);
  }

  teardownCurrentView() {
    if (this.cleanupCatalog) {
      this.cleanupCatalog();
      this.cleanupCatalog = null;
    }
    if (this.activeWorkspace) {
      this.activeWorkspace.destroy();
      this.activeWorkspace = null;
    }
  }

  renderError(err) {
    this.rootEl.innerHTML = "";
    const screen = document.createElement("div");
    screen.className = "screen loading-screen";
    screen.innerHTML = `<h2>Oops! Could not open the coloring book.</h2>
      <p>${String(err?.message || err || "Unknown error")}</p>`;
    const retry = document.createElement("button");
    retry.type = "button";
    retry.className = "btn btn-primary";
    retry.textContent = "Try again";
    retry.addEventListener("click", () => this.init());
    screen.append(retry);
    this.rootEl.append(screen);
  }
}

const appRoot = document.getElementById("app");
const app = new ColoringBookApp(appRoot);
app.init();
