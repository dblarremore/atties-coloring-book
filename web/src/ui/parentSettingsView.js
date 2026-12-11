import { EFFECT_OPTIONS, TOOL_OPTIONS } from "../model/constants.js";

/**
 * Renders the Parent Settings overlay screen.
 */
export function renderParentSettingsView({
  container,
  settings,
  currentDrawingTitle,
  offlineStatus,
  onUpdateSettings,
  onExportPng,
  onBack,
}) {
  const overlay = document.createElement("div");
  overlay.className = "settings-overlay";
  overlay.dataset.testid = "parent-settings-screen";

  const header = document.createElement("header");
  header.className = "top-bar";

  const backBtn = document.createElement("button");
  backBtn.type = "button";
  backBtn.className = "btn btn-surface";
  backBtn.dataset.testid = "settings-back-btn";
  backBtn.textContent = "← Back";
  backBtn.addEventListener("click", () => {
    overlay.remove();
    onBack?.();
  });

  const title = document.createElement("h1");
  title.className = "workspace-title";
  title.textContent = "Parent Settings";

  header.append(backBtn, title);

  const scrollArea = document.createElement("div");
  scrollArea.className = "settings-scroll";

  const content = document.createElement("div");
  content.className = "settings-content";

  let localSettings = { ...settings };

  const persist = (patch) => {
    localSettings = { ...localSettings, ...patch };
    onUpdateSettings(localSettings);
  };

  // Drawing Behavior Card
  const behaviorCard = createSettingsCard("Coloring & Apple Pencil");
  behaviorCard.append(
    createToggleRow({
      id: "setting-strict-mode",
      title: "Stay within lines",
      description: "Clip brush and eraser strokes to the shape where you start.",
      checked: localSettings.strictMode,
      onChange: (checked) => persist({ strictMode: checked }),
    }),
    createToggleRow({
      id: "setting-pencil-only",
      title: "Apple Pencil only on canvas",
      description:
        "Ignore finger touches while coloring (buttons still work with fingers). Palm rejection is always active.",
      checked: localSettings.pencilOnly,
      onChange: (checked) => persist({ pencilOnly: checked }),
    }),
    createToggleRow({
      id: "setting-pressure",
      title: "Gentle Apple Pencil pressure",
      description: "Subtly vary brush thickness with Pencil pressure while keeping light strokes visible.",
      checked: localSettings.pressureSensitivity,
      onChange: (checked) => persist({ pressureSensitivity: checked }),
    }),
  );

  // Defaults Card
  const defaultsCard = createSettingsCard("Defaults for new pictures");
  defaultsCard.append(
    createChoiceRow({
      id: "setting-default-tool",
      title: "Default tool",
      options: TOOL_OPTIONS,
      selected: localSettings.defaultTool,
      onChange: (val) => persist({ defaultTool: val }),
    }),
    createChoiceRow({
      id: "setting-default-effect",
      title: "Default style",
      options: EFFECT_OPTIONS,
      selected: localSettings.defaultEffect,
      onChange: (val) => persist({ defaultEffect: val }),
    }),
  );

  // Export Card
  const exportCard = createSettingsCard("Save & Export");
  const exportNotice = document.createElement("p");
  exportNotice.className = "settings-notice";
  exportNotice.dataset.testid = "export-notice";
  exportNotice.hidden = true;

  if (currentDrawingTitle) {
    const exportRow = document.createElement("div");
    exportRow.className = "settings-row";
    const info = document.createElement("div");
    info.className = "settings-row-info";
    info.innerHTML = `<div class="settings-row-title">Export "${escapeHtml(currentDrawingTitle)}" as PNG</div>
      <div class="settings-row-desc">Save a full-resolution PNG copy to Photos or Files.</div>`;

    const exportBtn = document.createElement("button");
    exportBtn.type = "button";
    exportBtn.className = "btn btn-primary";
    exportBtn.dataset.testid = "export-png-btn";
    exportBtn.textContent = "Export PNG";
    exportBtn.addEventListener("click", async () => {
      exportBtn.disabled = true;
      exportNotice.hidden = false;
      exportNotice.className = "settings-notice";
      exportNotice.textContent = "Creating PNG…";
      try {
        const result = await onExportPng();
        exportNotice.textContent = `Saved ${currentDrawingTitle} (${result.width} × ${result.height} PNG).`;
      } catch (err) {
        exportNotice.className = "settings-notice is-error";
        exportNotice.textContent = err?.message || "Could not export the picture.";
      } finally {
        exportBtn.disabled = false;
      }
    });

    exportRow.append(info, exportBtn);
    exportCard.append(exportRow, exportNotice);
  } else {
    const hint = document.createElement("p");
    hint.className = "settings-row-desc";
    hint.textContent = "Open any picture to export a full-resolution PNG copy.";
    exportCard.append(hint);
  }

  // Offline Airplane Mode Card
  const offlineCard = createSettingsCard("Airplane Mode & Offline Status");
  const statusEl = document.createElement("p");
  statusEl.className = "settings-row-desc";
  statusEl.dataset.testid = "settings-offline-status";
  statusEl.textContent = offlineStatus?.ready
    ? "All drawings and the app shell are cached on this device. Ready for Airplane Mode!"
    : "Caching drawings for offline use. Keep this page open briefly on Wi-Fi before going into Airplane Mode.";
  offlineCard.append(statusEl);

  content.append(behaviorCard, defaultsCard, exportCard, offlineCard);
  scrollArea.append(content);
  overlay.append(header, scrollArea);
  container.append(overlay);
  return overlay;
}

function createSettingsCard(heading) {
  const card = document.createElement("section");
  card.className = "settings-card";
  const h2 = document.createElement("h2");
  h2.className = "settings-card-title";
  h2.textContent = heading;
  card.append(h2);
  return card;
}

function createToggleRow({ id, title, description, checked, onChange }) {
  const label = document.createElement("label");
  label.className = "settings-row settings-toggle-row";
  label.htmlFor = id;

  const info = document.createElement("div");
  info.className = "settings-row-info";
  info.innerHTML = `<div class="settings-row-title">${escapeHtml(title)}</div>
    <div class="settings-row-desc">${escapeHtml(description)}</div>`;

  const input = document.createElement("input");
  input.type = "checkbox";
  input.id = id;
  input.dataset.testid = id;
  input.className = "toggle-input";
  input.checked = Boolean(checked);
  input.addEventListener("change", () => onChange(input.checked));

  label.append(info, input);
  return label;
}

function createChoiceRow({ id, title, options, selected, onChange }) {
  const row = document.createElement("div");
  row.className = "settings-choice-block";

  const titleEl = document.createElement("div");
  titleEl.className = "settings-row-title";
  titleEl.textContent = title;

  const group = document.createElement("div");
  group.className = "segmented-group";

  let current = selected;
  const buttons = [];

  for (const opt of options) {
    const btn = document.createElement("button");
    btn.type = "button";
    btn.className = `segmented-btn ${opt.id === current ? "is-selected" : ""}`;
    btn.dataset.testid = `${id}-${opt.id}`;
    btn.textContent = opt.label;
    btn.addEventListener("click", () => {
      current = opt.id;
      for (const b of buttons) {
        b.classList.toggle("is-selected", b === btn);
      }
      onChange(opt.id);
    });
    buttons.push(btn);
    group.append(btn);
  }

  row.append(titleEl, group);
  return row;
}

function escapeHtml(text) {
  return String(text)
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;");
}
