import { PARENT_HOLD_DURATION_MS } from "../model/constants.js";
import { createParentChallenge } from "../model/parentGate.js";

/**
 * Creates a hold-for-3-seconds button with a live visual fill progress bar.
 * Prevents accidental toddler taps while giving clear feedback to a parent.
 */
export function createParentHoldButton({
  label = "Parent",
  holdDurationMs = PARENT_HOLD_DURATION_MS,
  className = "",
  testId = "parent-hold-btn",
  onHoldComplete,
}) {
  const button = document.createElement("button");
  button.type = "button";
  button.className = `btn btn-hold ${className}`.trim();
  button.dataset.testid = testId;
  button.setAttribute("aria-label", `Hold ${label} for 3 seconds`);

  const progressFill = document.createElement("span");
  progressFill.className = "hold-progress-fill";

  const textSpan = document.createElement("span");
  textSpan.className = "hold-label";
  textSpan.textContent = `Hold ${label}`;

  button.append(progressFill, textSpan);

  let holdTimer = null;
  let rafId = null;
  let holdStart = 0;
  let activePointerId = null;

  const cancelHold = () => {
    if (holdTimer !== null) {
      clearTimeout(holdTimer);
      holdTimer = null;
    }
    if (rafId !== null) {
      cancelAnimationFrame(rafId);
      rafId = null;
    }
    activePointerId = null;
    button.classList.remove("is-holding");
    progressFill.style.width = "0%";
    textSpan.textContent = `Hold ${label}`;
  };

  const updateProgress = () => {
    if (activePointerId === null) return;
    const elapsed = performance.now() - holdStart;
    const pct = Math.min(100, (elapsed / holdDurationMs) * 100);
    progressFill.style.width = `${pct}%`;
    if (pct < 100) {
      rafId = requestAnimationFrame(updateProgress);
    }
  };

  button.addEventListener("pointerdown", (event) => {
    if (event.pointerType === "mouse" && event.button !== 0) return;
    event.preventDefault();
    cancelHold();
    activePointerId = event.pointerId;
    holdStart = performance.now();
    button.classList.add("is-holding");
    textSpan.textContent = "Keep holding…";
    try {
      button.setPointerCapture(event.pointerId);
    } catch {
      // Ignore synthetic events
    }
    rafId = requestAnimationFrame(updateProgress);
    holdTimer = setTimeout(() => {
      cancelHold();
      onHoldComplete?.();
    }, holdDurationMs);
  });

  const endHandler = (event) => {
    if (activePointerId !== null && event.pointerId === activePointerId) {
      cancelHold();
    }
  };

  button.addEventListener("pointerup", endHandler);
  button.addEventListener("pointercancel", endHandler);
  button.addEventListener("lostpointercapture", cancelHold);
  button.addEventListener("contextmenu", (e) => e.preventDefault());

  return button;
}

/**
 * Displays the randomized "Which number is bigger?" Parent Check modal.
 */
export function openParentChallengeModal({ onPassed, onDismiss }) {
  const overlay = document.createElement("div");
  overlay.className = "modal-overlay";
  overlay.dataset.testid = "parent-challenge-modal";
  overlay.setAttribute("role", "dialog");
  overlay.setAttribute("aria-modal", "true");

  const card = document.createElement("div");
  card.className = "modal-card";

  const title = document.createElement("h2");
  title.className = "modal-title";
  title.textContent = "Parent check";

  const prompt = document.createElement("p");
  prompt.className = "modal-prompt";
  prompt.textContent = "Which number is bigger?";

  const feedback = document.createElement("p");
  feedback.className = "modal-error";
  feedback.hidden = true;
  feedback.textContent = "Not quite. Try this one.";

  const choicesRow = document.createElement("div");
  choicesRow.className = "modal-choices";

  const btnA = document.createElement("button");
  btnA.type = "button";
  btnA.className = "btn btn-primary btn-choice";
  btnA.dataset.testid = "challenge-choice-a";

  const btnB = document.createElement("button");
  btnB.type = "button";
  btnB.className = "btn btn-outline btn-choice";
  btnB.dataset.testid = "challenge-choice-b";

  choicesRow.append(btnA, btnB);

  const actions = document.createElement("div");
  actions.className = "modal-actions";
  const cancelBtn = document.createElement("button");
  cancelBtn.type = "button";
  cancelBtn.className = "btn btn-text";
  cancelBtn.textContent = "Cancel";
  actions.append(cancelBtn);

  card.append(title, prompt, feedback, choicesRow, actions);
  overlay.append(card);

  let challenge = createParentChallenge();

  const renderChallenge = () => {
    btnA.textContent = String(challenge.first);
    btnA.dataset.value = String(challenge.first);
    btnB.textContent = String(challenge.second);
    btnB.dataset.value = String(challenge.second);
  };

  const close = () => {
    overlay.remove();
  };

  const checkAnswer = (value) => {
    if (challenge.accepts(value)) {
      close();
      onPassed?.();
    } else {
      feedback.hidden = false;
      challenge = createParentChallenge();
      renderChallenge();
    }
  };

  btnA.addEventListener("click", () => checkAnswer(challenge.first));
  btnB.addEventListener("click", () => checkAnswer(challenge.second));
  cancelBtn.addEventListener("click", () => {
    close();
    onDismiss?.();
  });
  overlay.addEventListener("click", (e) => {
    if (e.target === overlay) {
      close();
      onDismiss?.();
    }
  });

  renderChallenge();
  document.body.append(overlay);
  return overlay;
}

/**
 * Displays the named confirmation dialog before clearing a coloring page.
 */
export function openClearConfirmationModal({ drawingTitle, onConfirm, onCancel }) {
  const overlay = document.createElement("div");
  overlay.className = "modal-overlay";
  overlay.dataset.testid = "clear-confirm-modal";
  overlay.setAttribute("role", "dialog");
  overlay.setAttribute("aria-modal", "true");

  const card = document.createElement("div");
  card.className = "modal-card";

  const title = document.createElement("h2");
  title.className = "modal-title";
  title.textContent = `Start ${drawingTitle} over?`;

  const body = document.createElement("p");
  body.className = "modal-body";
  body.textContent = `All color on ${drawingTitle} will be cleared.`;

  const actions = document.createElement("div");
  actions.className = "modal-actions";

  const keepBtn = document.createElement("button");
  keepBtn.type = "button";
  keepBtn.className = "btn btn-outline";
  keepBtn.textContent = "Keep coloring";

  const clearBtn = document.createElement("button");
  clearBtn.type = "button";
  clearBtn.className = "btn btn-danger";
  clearBtn.dataset.testid = "confirm-clear-btn";
  clearBtn.textContent = "Clear picture";

  actions.append(keepBtn, clearBtn);
  card.append(title, body, actions);
  overlay.append(card);

  const close = () => overlay.remove();

  keepBtn.addEventListener("click", () => {
    close();
    onCancel?.();
  });
  clearBtn.addEventListener("click", () => {
    close();
    onConfirm?.();
  });
  overlay.addEventListener("click", (e) => {
    if (e.target === overlay) {
      close();
      onCancel?.();
    }
  });

  document.body.append(overlay);
  return overlay;
}
