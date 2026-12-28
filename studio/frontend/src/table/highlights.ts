// Table rows highlighted by the user: a click highlights a row, another click removes the highlight.

import { createSignal } from 'solid-js';

export type Highlights<R> = {
  /** Reactive. */
  has: (row: R) => boolean;
  toggle: (row: R) => void;
  clear: () => void;
};

/**
 * Highlighted rows of one table. Created outside the component, so they are still there after switching screens.
 *
 * @param key identifies the row when its data arrives again as a new object; by default the object itself
 */
export function rowHighlights<R>(key: (row: R) => unknown = (row) => row): Highlights<R> {
  const [keys, setKeys] = createSignal<ReadonlySet<unknown>>(new Set());
  return {
    has: (row) => keys().size > 0 && keys().has(key(row)),
    toggle: (row) => {
      const next = new Set(keys());
      if (!next.delete(key(row))) {
        next.add(key(row));
      }
      setKeys(next);
    },
    clear: () => setKeys(new Set()),
  };
}

const DRAG_DISTANCE = 4;
let pressed = { x: 0, y: 0 };

/** onMouseDown of a row that can be highlighted: lets isRowClick tell a click from a drag. */
export function rowPressed(event: MouseEvent) {
  pressed = { x: event.clientX, y: event.clientY };
}

/** False for clicks on a button or link in the row, and at the end of selecting text with the mouse. */
export function isRowClick(event: MouseEvent): boolean {
  const dragged = Math.hypot(event.clientX - pressed.x, event.clientY - pressed.y) > DRAG_DISTANCE;
  return !dragged && !(event.target as Element).closest('button, a, [popover]');
}
