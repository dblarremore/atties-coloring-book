/**
 * Pure Pointer Events state machine with first-class Apple Pencil support:
 * - High-rate coalesced events for smooth curves
 * - Palm rejection (active pen blocks touch, 450ms post-pen grace window,
 *   90ms touch-to-pen handoff cancellation, large-contact palm geometry filter)
 * - Optional Pencil-only mode (Parent Setting)
 * - Optional gentle pressure sensitivity curve for Apple Pencil
 */

export const PALM_GRACE_MS = 450;
export const PALM_HANDOFF_MS = 90;
export const PALM_CONTACT_THRESHOLD_PX = 48;
export const MIN_POINT_DISTANCE = 1.5;

/**
 * Computes effective brush width with a gentle, toddler-friendly pressure curve.
 * Never drops below 76% of the chosen brush width so light touches stay visible.
 */
export function computeEffectiveStrokeWidth(baseWidth, pressure, pointerType, pressureSensitivityEnabled) {
  if (!pressureSensitivityEnabled || pointerType !== "pen") {
    return baseWidth;
  }
  if (typeof pressure !== "number" || !Number.isFinite(pressure) || pressure <= 0) {
    return baseWidth;
  }
  const clamped = Math.max(0.05, Math.min(1, pressure));
  const factor = 0.76 + 0.48 * Math.pow(clamped, 0.85);
  return Math.round(baseWidth * factor * 10) / 10;
}

export class PointerInputController {
  constructor(callbacks) {
    this.callbacks = callbacks;
    this.pencilOnly = false;
    this.pressureSensitivity = true;
    this.baseWidth = 36;

    this.activePointerId = null;
    this.activePointerType = null;
    this.activeStrokeStartMs = 0;
    this.lastPoint = null;
    this.lastPenUpMs = -Infinity;
    this.hasSeenPen = false;
  }

  configure({ pencilOnly, pressureSensitivity, baseWidth } = {}) {
    if (typeof pencilOnly === "boolean") this.pencilOnly = pencilOnly;
    if (typeof pressureSensitivity === "boolean") this.pressureSensitivity = pressureSensitivity;
    if (typeof baseWidth === "number") this.baseWidth = baseWidth;
  }

  shouldRejectTouch(event, nowMs) {
    if (event.pointerType !== "touch") return false;
    if (this.pencilOnly) return true;
    if (this.activePointerType === "pen") return true;
    if (nowMs - this.lastPenUpMs < PALM_GRACE_MS) return true;
    if (
      this.hasSeenPen &&
      ((event.width || 0) > PALM_CONTACT_THRESHOLD_PX || (event.height || 0) > PALM_CONTACT_THRESHOLD_PX)
    ) {
      return true;
    }
    return false;
  }

  handlePointerDown(event, mapToDrawing, nowMs = Date.now()) {
    const pointerType = event.pointerType || "mouse";
    if (pointerType === "mouse" && typeof event.button === "number" && event.button !== 0) {
      return false;
    }

    if (pointerType === "pen") {
      this.hasSeenPen = true;
    }

    if (this.shouldRejectTouch(event, nowMs)) {
      return false;
    }

    // If a touch just started (< 90ms ago) and Apple Pencil lands, treat touch as accidental palm
    if (pointerType === "pen" && this.activePointerId !== null && this.activePointerType === "touch") {
      if (nowMs - this.activeStrokeStartMs <= PALM_HANDOFF_MS) {
        this.callbacks.onCancel?.();
        this.resetActive();
      } else {
        return false;
      }
    } else if (this.activePointerId !== null) {
      // Ignore secondary simultaneous pointers (multi-touch palm/finger noise)
      return false;
    }

    const mapped = mapToDrawing(event.clientX, event.clientY);
    if (!mapped) return false;

    const width = computeEffectiveStrokeWidth(
      this.baseWidth,
      event.pressure,
      pointerType,
      this.pressureSensitivity,
    );
    const point = { x: mapped.x, y: mapped.y, w: width };

    const consumedAsTap = this.callbacks.onStart?.(point, pointerType, event);
    if (consumedAsTap === "tap") {
      if (pointerType === "pen") {
        this.lastPenUpMs = nowMs;
      }
      return true;
    }
    if (consumedAsTap === false) {
      return false;
    }

    this.activePointerId = event.pointerId;
    this.activePointerType = pointerType;
    this.activeStrokeStartMs = nowMs;
    this.lastPoint = point;
    return true;
  }

  handlePointerMove(event, mapToDrawing) {
    if (this.activePointerId === null || event.pointerId !== this.activePointerId) {
      return false;
    }

    const pointerType = event.pointerType || this.activePointerType || "mouse";
    const samples =
      typeof event.getCoalescedEvents === "function" ? event.getCoalescedEvents() : null;
    const eventsToProcess = samples && samples.length > 0 ? samples : [event];

    const appended = [];
    for (const sample of eventsToProcess) {
      const mapped = mapToDrawing(sample.clientX, sample.clientY);
      if (!mapped) continue;

      if (this.lastPoint) {
        const dist = Math.hypot(mapped.x - this.lastPoint.x, mapped.y - this.lastPoint.y);
        if (dist < MIN_POINT_DISTANCE) continue;
      }

      const width = computeEffectiveStrokeWidth(
        this.baseWidth,
        sample.pressure,
        pointerType,
        this.pressureSensitivity,
      );
      const pt = { x: mapped.x, y: mapped.y, w: width };
      this.lastPoint = pt;
      appended.push(pt);
    }

    if (appended.length > 0) {
      this.callbacks.onMove?.(appended, pointerType);
    }
    return true;
  }

  handlePointerUp(event, mapToDrawing, nowMs = Date.now()) {
    if (this.activePointerId === null || event.pointerId !== this.activePointerId) {
      return false;
    }
    const pointerType = this.activePointerType;
    const mapped = mapToDrawing(event.clientX, event.clientY);
    let finalPoint = null;
    if (mapped) {
      const width = computeEffectiveStrokeWidth(
        this.baseWidth,
        event.pressure,
        pointerType,
        this.pressureSensitivity,
      );
      finalPoint = { x: mapped.x, y: mapped.y, w: width };
    }
    if (pointerType === "pen") {
      this.lastPenUpMs = nowMs;
    }
    this.resetActive();
    this.callbacks.onEnd?.(finalPoint, pointerType);
    return true;
  }

  handlePointerCancel(event, nowMs = Date.now()) {
    if (this.activePointerId === null || event.pointerId !== this.activePointerId) {
      return false;
    }
    if (this.activePointerType === "pen") {
      this.lastPenUpMs = nowMs;
    }
    this.resetActive();
    this.callbacks.onCancel?.();
    return true;
  }

  resetActive() {
    this.activePointerId = null;
    this.activePointerType = null;
    this.activeStrokeStartMs = 0;
    this.lastPoint = null;
  }
}
