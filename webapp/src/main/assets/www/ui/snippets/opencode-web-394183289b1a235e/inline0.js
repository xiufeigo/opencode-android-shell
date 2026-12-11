export function initialPointer() {
  const hoverNone = matchMedia('(hover: none)').matches;
  const coarse = matchMedia('(pointer: coarse)').matches;
  return (hoverNone ? 1 : 0) | (hoverNone && coarse ? 2 : 0);
}
export function initialCpuCanvasOnly() {
  return !(globalThis.navigator && 'gpu' in globalThis.navigator) || globalThis.RUNE_CPU_FIRST === 'only';
}
export function watchPermanentCpuCanvas(onPermanent) {
  if (typeof PerformanceObserver === 'undefined') return;
  const marks = new Set(['web.gpu.failed', 'web.handover.failed', 'web.gpu.lost']);
  const layerFailedGpuCanvas = () => {
    const layer = () => {
      for (const canvas of document.querySelectorAll('canvas')) {
        if (canvas.style.position !== 'fixed' || canvas.style.inset !== '0px') continue;
        if (canvas.style.opacity === '0') {
          // The GPU canvas remains the touch input target even when WebGPU itself failed.
          // Keep it hit-testable underneath the opaque CPU canvas; hiding it fixes the
          // black compositor layer but leaves the whole canvas UI unable to receive input.
          canvas.style.display = 'block';
          canvas.style.zIndex = '0';
        } else {
          canvas.style.zIndex = '2';
        }
      }
    };
    layer();
    setTimeout(layer, 0);
    setTimeout(layer, 250);
  };
  const obs = new PerformanceObserver(list => {
    for (const entry of list.getEntries()) {
      if (marks.has(entry.name)) {
        obs.disconnect();
        layerFailedGpuCanvas();
        onPermanent();
        return;
      }
    }
  });
  try { obs.observe({ type: 'mark', buffered: true }); } catch {}
}
export function watchKeyboardDismiss(onDismiss) {
  let touchDown = 0;
  window.addEventListener('touchstart', () => { touchDown++; }, { passive: true, capture: true });
  const end = () => { touchDown = Math.max(0, touchDown - 1); };
  window.addEventListener('touchend', end, { passive: true, capture: true });
  window.addEventListener('touchcancel', end, { passive: true, capture: true });
  window.addEventListener('focusout', ev => {
    const tag = ev.target?.tagName;
    if (tag !== 'TEXTAREA' && tag !== 'INPUT') return;
    queueMicrotask(() => {
      if (touchDown > 0) return;
      const a = document.activeElement?.tagName;
      if (a === 'TEXTAREA' || a === 'INPUT') return;
      onDismiss();
    });
  });
}
