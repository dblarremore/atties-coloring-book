import { APP_TITLE } from "../model/constants.js";
import { DrawingProgressState } from "../model/progress.js";
import { createEmptySession } from "../model/commands.js";
import {
  calculateViewportPlacement,
  compileDrawing,
  deriveArtworkState,
  renderCompiledDrawing,
} from "../engine/renderer.js";
import { createParentHoldButton } from "./parentGateUI.js";

const CATEGORY_ICONS = {
  All: "🎨",
  Favorites: "⭐",
  Ocean: "🐳",
  Animals: "🦁",
  Space: "🚀",
  Dinosaurs: "🦕",
  Nature: "🌻",
  "Things That Go": "🚂",
  Family: "🏡",
  Robots: "🤖",
};

const ACTIVE_STATES = new Set([
  DrawingProgressState.IN_PROGRESS,
  DrawingProgressState.COMPLETE,
]);

/**
 * Renders the toddler-friendly iPad catalog screen with category pills,
 * active-first sorting, saved thumbnail previews, and progress badges.
 */
export function renderCatalogView({
  container,
  catalog,
  summaries,
  selectedCategory,
  offlineStatus,
  catalogRepo,
  storage,
  onCategoryChange,
  onSelectDrawing,
  onParentRequested,
}) {
  container.innerHTML = "";
  const root = document.createElement("div");
  root.className = "screen catalog-screen";
  root.dataset.testid = "catalog-screen";

  // Top Header
  const header = document.createElement("header");
  header.className = "top-bar catalog-header";

  const titleGroup = document.createElement("div");
  titleGroup.className = "title-group";

  const h1 = document.createElement("h1");
  h1.className = "app-title";
  h1.textContent = APP_TITLE;

  const subtitle = document.createElement("p");
  subtitle.className = "app-subtitle";
  subtitle.textContent = "Pick a picture to color";

  titleGroup.append(h1, subtitle);

  const headerRight = document.createElement("div");
  headerRight.className = "header-actions";

  if (offlineStatus) {
    const pill = document.createElement("span");
    pill.className = `offline-pill ${offlineStatus.ready ? "is-ready" : ""}`;
    pill.dataset.testid = "offline-pill";
    pill.textContent = offlineStatus.label;
    headerRight.append(pill);
  }

  const parentBtn = createParentHoldButton({
    label: "Parent",
    testId: "catalog-parent-btn",
    onHoldComplete: onParentRequested,
  });
  headerRight.append(parentBtn);

  header.append(titleGroup, headerRight);

  // Category Pills
  const categories = ["All", ...new Set(catalog.entries.map((e) => e.category))];
  const categoryBar = document.createElement("nav");
  categoryBar.className = "category-bar";
  categoryBar.setAttribute("aria-label", "Drawing categories");

  for (const cat of categories) {
    const pill = document.createElement("button");
    pill.type = "button";
    pill.className = `category-pill ${cat === selectedCategory ? "is-selected" : ""}`;
    pill.dataset.category = cat;
    const icon = CATEGORY_ICONS[cat] || "✨";
    pill.textContent = `${icon} ${cat}`;
    pill.addEventListener("click", () => onCategoryChange(cat));
    categoryBar.append(pill);
  }

  // Sort entries: active progress first (newest first), then original catalog order
  const orderMap = new Map(catalog.entries.map((e, idx) => [e.id, idx]));
  const filtered =
    selectedCategory === "All"
      ? [...catalog.entries]
      : catalog.entries.filter((e) => e.category === selectedCategory);

  filtered.sort((a, b) => {
    const sumA = summaries.get(a.id);
    const sumB = summaries.get(b.id);
    const activeA = sumA && ACTIVE_STATES.has(sumA.state) ? 1 : 0;
    const activeB = sumB && ACTIVE_STATES.has(sumB.state) ? 1 : 0;
    if (activeA !== activeB) return activeB - activeA;
    const timeA = sumA?.updatedAtEpochMs || 0;
    const timeB = sumB?.updatedAtEpochMs || 0;
    if (activeA && timeA !== timeB) return timeB - timeA;
    return (orderMap.get(a.id) ?? 0) - (orderMap.get(b.id) ?? 0);
  });

  // Card Grid
  const gridWrapper = document.createElement("main");
  gridWrapper.className = "catalog-grid-wrapper";

  const grid = document.createElement("div");
  grid.className = "catalog-grid";
  grid.dataset.testid = "catalog-grid";

  const observedCards = [];
  const io =
    typeof IntersectionObserver === "function"
      ? new IntersectionObserver(
          (entries) => {
            for (const entry of entries) {
              if (entry.isIntersecting) {
                const loader = entry.target._loadPreview;
                if (loader) {
                  entry.target._loadPreview = null;
                  loader();
                }
                io.unobserve(entry.target);
              }
            }
          },
          { root: gridWrapper, rootMargin: "200px" },
        )
      : null;

  for (const entry of filtered) {
    const summary = summaries.get(entry.id) || null;
    const card = createCatalogCard({
      entry,
      summary,
      catalogRepo,
      storage,
      onClick: () => onSelectDrawing(entry),
    });
    grid.append(card);
    if (io) {
      io.observe(card);
      observedCards.push(card);
    } else {
      card._loadPreview?.();
    }
  }

  gridWrapper.append(grid);
  root.append(header, categoryBar, gridWrapper);
  container.append(root);

  return () => {
    io?.disconnect();
    for (const card of observedCards) {
      card._cancelled = true;
    }
  };
}

function createCatalogCard({ entry, summary, catalogRepo, storage, onClick }) {
  const card = document.createElement("button");
  card.type = "button";
  card.className = "drawing-card";
  card.dataset.drawingId = entry.id;
  card.dataset.testid = `drawing-card-${entry.id}`;

  const previewBox = document.createElement("div");
  previewBox.className = "card-preview";

  const placeholder = document.createElement("div");
  placeholder.className = "card-preview-placeholder";
  placeholder.textContent = "Loading…";
  previewBox.append(placeholder);

  const footer = document.createElement("div");
  footer.className = "card-footer";

  const meta = document.createElement("div");
  meta.className = "card-meta";

  const titleEl = document.createElement("div");
  titleEl.className = "card-title";
  titleEl.textContent = entry.title;

  const categoryEl = document.createElement("div");
  categoryEl.className = "card-category";
  categoryEl.textContent = entry.category;

  meta.append(titleEl, categoryEl);

  const badge = createProgressBadge(summary);
  footer.append(meta, badge);

  card.append(previewBox, footer);
  card.addEventListener("click", onClick);

  card._loadPreview = async () => {
    try {
      // First try saved preview thumbnail from IndexedDB if the drawing has progress
      if (summary && summary.revision > 0) {
        const savedUrl = await storage.loadPreviewUrl(entry.id);
        if (card._cancelled) return;
        if (savedUrl) {
          const img = document.createElement("img");
          img.src = savedUrl;
          img.alt = "";
          img.className = "card-preview-img";
          previewBox.innerHTML = "";
          previewBox.append(img);
          return;
        }
      }

      // Otherwise render crisp preview (including raster lineArt overlay when present)
      const definition = await catalogRepo.loadDrawing(entry.id);
      const rasterLineArtImage = await catalogRepo.loadRasterLineArt(definition);
      if (card._cancelled) return;
      const compiled = compileDrawing(definition);
      const canvas = document.createElement("canvas");
      canvas.width = 400;
      canvas.height = 300;
      canvas.className = "card-preview-canvas";
      const ctx = canvas.getContext("2d");
      const placement = calculateViewportPlacement(
        canvas.width,
        canvas.height,
        definition.viewBox.width,
        definition.viewBox.height,
      );
      ctx.fillStyle = "#FFFFFF";
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.save();
      ctx.translate(placement.left, placement.top);
      ctx.scale(placement.scale, placement.scale);
      renderCompiledDrawing(ctx, compiled, deriveArtworkState(compiled, createEmptySession(), false), {
        lineArtMaxLongEdge: 512,
        rasterLineArtImage,
      });
      ctx.restore();

      previewBox.innerHTML = "";
      previewBox.append(canvas);
    } catch {
      if (!card._cancelled) {
        placeholder.textContent = "Preview unavailable";
      }
    }
  };

  return card;
}

function createProgressBadge(summary) {
  const badge = document.createElement("span");
  badge.dataset.testid = "progress-badge";
  const state = summary?.state || DrawingProgressState.UNTOUCHED;

  if (state === DrawingProgressState.COMPLETE) {
    badge.className = "progress-badge badge-complete";
    badge.textContent = "★ Done";
  } else if (state === DrawingProgressState.IN_PROGRESS) {
    badge.className = "progress-badge badge-progress";
    badge.textContent = `${summary?.completionPercent ?? 0}%`;
  } else {
    badge.className = "progress-badge badge-new";
    badge.textContent = "New";
  }
  return badge;
}
