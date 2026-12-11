import {
  BRUSH_WIDTH_OPTIONS,
  BrushWidth,
  EFFECT_OPTIONS,
  PALETTE,
  TOOL_OPTIONS,
} from "../model/constants.js";
import { ColoringCanvasController } from "../engine/canvasController.js";
import { createParentHoldButton } from "./parentGateUI.js";

const TOOL_ICONS = {
  brush: "🖌️",
  fill: "🪣",
  eraser: "🧽",
};

const EFFECT_ICONS = {
  solid: "●",
  linear_gradient: "◧",
  radial_gradient: "◉",
  sparkle: "✨",
};

function isLightHex(hex) {
  const clean = hex.replace("#", "");
  const r = parseInt(clean.slice(0, 2), 16);
  const g = parseInt(clean.slice(2, 4), 16);
  const b = parseInt(clean.slice(4, 6), 16);
  const luminance = (0.299 * r + 0.587 * g + 0.114 * b) / 255;
  return luminance > 0.65;
}

/**
 * Renders the coloring workspace screen and wires up the interactive Canvas controller.
 */
export function renderWorkspaceView({
  container,
  definition,
  initialSession,
  initialCheckpointCanvas,
  rasterLineArtImage,
  settings,
  onBack,
  onParentRequested,
  onClearRequested,
  onSessionPersist,
}) {
  container.innerHTML = "";

  const root = document.createElement("div");
  root.className = "screen workspace-screen";
  root.dataset.testid = "workspace-screen";

  // Top Bar
  const topBar = document.createElement("header");
  topBar.className = "top-bar workspace-header";

  const backBtn = document.createElement("button");
  backBtn.type = "button";
  backBtn.className = "btn btn-surface";
  backBtn.dataset.testid = "back-to-catalog-btn";
  backBtn.textContent = "← Pictures";
  backBtn.addEventListener("click", onBack);

  const titleEl = document.createElement("h1");
  titleEl.className = "workspace-title";
  titleEl.textContent = definition.title;

  const rightControls = document.createElement("div");
  rightControls.className = "header-actions";

  const pencilPill = document.createElement("span");
  pencilPill.className = "pencil-pill";
  pencilPill.dataset.testid = "pencil-only-indicator";
  pencilPill.textContent = "✏️ Pencil Only";
  pencilPill.hidden = !settings.pencilOnly;

  const saveStatus = document.createElement("span");
  saveStatus.className = "save-status";
  saveStatus.dataset.testid = "save-status";
  saveStatus.textContent = "Saved";

  const parentBtn = createParentHoldButton({
    label: "Parent",
    testId: "workspace-parent-btn",
    onHoldComplete: onParentRequested,
  });

  const undoBtn = document.createElement("button");
  undoBtn.type = "button";
  undoBtn.className = "btn btn-surface";
  undoBtn.dataset.testid = "undo-btn";
  undoBtn.textContent = "↶ Undo";
  undoBtn.disabled = !(initialSession?.commands?.length > 0);

  const redoBtn = document.createElement("button");
  redoBtn.type = "button";
  redoBtn.className = "btn btn-surface";
  redoBtn.dataset.testid = "redo-btn";
  redoBtn.textContent = "↷ Redo";
  redoBtn.disabled = !(initialSession?.redoCommands?.length > 0);

  rightControls.append(pencilPill, saveStatus, parentBtn, undoBtn, redoBtn);
  topBar.append(backBtn, titleEl, rightControls);

  // Body: Left Tool Panel + Right Canvas Stage
  const body = document.createElement("div");
  body.className = "workspace-body";

  const toolPanel = document.createElement("aside");
  toolPanel.className = "tool-panel";
  toolPanel.setAttribute("aria-label", "Drawing tools");

  let selectedTool = settings.defaultTool;
  let selectedColor = PALETTE[0].hex;
  let selectedWidth = BrushWidth.MEDIUM;
  let selectedEffect = settings.defaultEffect;

  // Tool Section
  const toolButtons = new Map();
  const toolSection = createToolSection("Tool");
  const toolGroup = document.createElement("div");
  toolGroup.className = "tool-button-stack";
  for (const opt of TOOL_OPTIONS) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "tool-choice-btn";
    btn.dataset.testid = `tool-${opt.id}`;
    btn.textContent = `${TOOL_ICONS[opt.id] || ""} ${opt.label}`.trim();
    btn.addEventListener("click", () => {
      selectedTool = opt.id;
      syncToolUI();
    });
    toolButtons.set(opt.id, btn);
    toolGroup.append(btn);
  }
  toolSection.append(toolGroup);

  // Color Palette Section
  const colorButtons = new Map();
  const colorSection = createToolSection("Color");
  const paletteGrid = document.createElement("div");
  paletteGrid.className = "palette-grid";
  for (const swatch of PALETTE) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "color-swatch";
    btn.dataset.testid = `color-${swatch.name.toLowerCase()}`;
    btn.dataset.color = swatch.hex;
    btn.setAttribute("aria-label", swatch.name);
    btn.style.backgroundColor = swatch.hex;
    if (swatch.hex === "#FFFFFF") {
      btn.classList.add("is-white-swatch");
    }
    btn.addEventListener("click", () => {
      selectedColor = swatch.hex;
      syncToolUI();
    });
    colorButtons.set(swatch.hex, btn);
    paletteGrid.append(btn);
  }
  colorSection.append(paletteGrid);

  // Style Section
  const effectButtons = new Map();
  const styleSection = createToolSection("Style");
  const styleGroup = document.createElement("div");
  styleGroup.className = "tool-button-stack";
  for (const opt of EFFECT_OPTIONS) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "tool-choice-btn";
    btn.dataset.testid = `style-${opt.id}`;
    btn.textContent = `${EFFECT_ICONS[opt.id] || ""} ${opt.label}`.trim();
    btn.addEventListener("click", () => {
      selectedEffect = opt.id;
      syncToolUI();
    });
    effectButtons.set(opt.id, btn);
    styleGroup.append(btn);
  }
  styleSection.append(styleGroup);

  // Brush / Eraser Size Section
  const widthButtons = new Map();
  const sizeSection = createToolSection("Brush / eraser size");
  const sizeGroup = document.createElement("div");
  sizeGroup.className = "tool-button-stack";
  for (const opt of BRUSH_WIDTH_OPTIONS) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = "tool-choice-btn size-btn";
    btn.dataset.testid = `size-${opt.id}`;
    const dotSize = opt.id === "thin" ? 10 : opt.id === "medium" ? 16 : 24;
    btn.innerHTML = `<span class="size-dot" style="width:${dotSize}px;height:${dotSize}px"></span><span>${opt.label}</span>`;
    btn.addEventListener("click", () => {
      selectedWidth = opt.width;
      syncToolUI();
    });
    widthButtons.set(opt.width, btn);
    sizeGroup.append(btn);
  }
  sizeSection.append(sizeGroup);

  // Hold to Clear Button
  const clearHoldBtn = createParentHoldButton({
    label: "to clear",
    className: "btn-clear-hold",
    testId: "clear-hold-btn",
    onHoldComplete: onClearRequested,
  });

  toolPanel.append(toolSection, colorSection, styleSection, sizeSection, clearHoldBtn);

  // Canvas Stage
  const stage = document.createElement("main");
  stage.className = "canvas-stage";

  const canvasCard = document.createElement("div");
  canvasCard.className = "canvas-card";

  const canvas = document.createElement("canvas");
  canvas.className = "coloring-canvas";
  canvas.dataset.testid = "coloring-canvas";
  canvas.setAttribute("aria-label", `${definition.title} coloring canvas`);

  canvasCard.append(canvas);
  stage.append(canvasCard);

  body.append(toolPanel, stage);
  root.append(topBar, body);
  container.append(root);

  let latestRevision = initialSession?.revision || 0;

  const controller = new ColoringCanvasController(canvas, {
    onHistoryChanged: ({ canUndo, canRedo }) => {
      undoBtn.disabled = !canUndo;
      redoBtn.disabled = !canRedo;
    },
    onSessionChanged: (session, checkpointCanvas) => {
      latestRevision = session.revision;
      saveStatus.textContent = "Saving…";
      saveStatus.classList.add("is-saving");
      Promise.resolve(
        onSessionPersist({
          definition,
          compiledDrawing: controller.getCompiledDrawing(),
          session,
          checkpointCanvas,
          rasterLineArtImage,
        }),
      )
        .then(() => {
          if (session.revision === latestRevision) {
            saveStatus.textContent = "Saved";
            saveStatus.classList.remove("is-saving");
          }
        })
        .catch(() => {
          saveStatus.textContent = "Save problem";
          saveStatus.classList.remove("is-saving");
        });
    },
  });

  const syncToolUI = () => {
    for (const [id, btn] of toolButtons.entries()) {
      btn.classList.toggle("is-selected", id === selectedTool);
      btn.setAttribute("aria-pressed", String(id === selectedTool));
    }
    for (const [hex, btn] of colorButtons.entries()) {
      const isSelected = hex === selectedColor;
      btn.classList.toggle("is-selected", isSelected);
      btn.setAttribute("aria-pressed", String(isSelected));
      btn.textContent = isSelected ? "✓" : "";
      btn.style.color = isLightHex(hex) ? "#29242F" : "#FFFFFF";
    }
    for (const [id, btn] of effectButtons.entries()) {
      btn.classList.toggle("is-selected", id === selectedEffect);
      btn.setAttribute("aria-pressed", String(id === selectedEffect));
    }
    for (const [width, btn] of widthButtons.entries()) {
      btn.classList.toggle("is-selected", width === selectedWidth);
      btn.setAttribute("aria-pressed", String(width === selectedWidth));
    }

    controller.setToolConfig({
      tool: selectedTool,
      color: selectedColor,
      width: selectedWidth,
      effect: selectedEffect,
      strictMode: settings.strictMode,
      pencilOnly: settings.pencilOnly,
      pressureSensitivity: settings.pressureSensitivity,
    });
  };

  undoBtn.addEventListener("click", () => controller.undo());
  redoBtn.addEventListener("click", () => controller.redo());

  syncToolUI();
  controller.setDrawing(
    definition,
    initialSession,
    initialCheckpointCanvas,
    rasterLineArtImage,
  );

  // Trigger a resize pass right after mount to guarantee exact dimensions
  requestAnimationFrame(() => controller.resize());

  return {
    controller,
    applySettings(nextSettings) {
      settings = nextSettings;
      pencilPill.hidden = !nextSettings.pencilOnly;
      controller.setToolConfig({
        strictMode: nextSettings.strictMode,
        pencilOnly: nextSettings.pencilOnly,
        pressureSensitivity: nextSettings.pressureSensitivity,
      });
    },
    clearArtwork() {
      return controller.clearArtwork();
    },
    destroy() {
      controller.destroy();
    },
  };
}

function createToolSection(labelText) {
  const section = document.createElement("section");
  section.className = "tool-section";
  const label = document.createElement("h2");
  label.className = "tool-label";
  label.textContent = labelText;
  section.append(label);
  return section;
}
