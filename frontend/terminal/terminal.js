import { Terminal as Xterm } from "@xterm/xterm"
import { FitAddon as XtermFit } from "@xterm/addon-fit"
import { SerializeAddon } from "@xterm/addon-serialize"
import css from "@xterm/xterm/css/xterm.css"

// xterm reserves 14 CSS px for the vertical scrollbar. Keep that layout and
// hit area stable for FitAddon and touch input; only narrow the mobile thumb's
// painted surface so a high-DPR phone does not show an oversized bar.
const XTERM_SCROLLBAR_WIDTH = 14
const MOBILE_SCROLLBAR_THUMB_WIDTH = 8

const scale = () => {
  // A stored preference wins on every screen; only a missing or invalid value
  // falls back to the narrow-screen default, so tablets keep full-size glyphs.
  const fallback = window.matchMedia("(max-width: 767px)").matches ? 0.65 : 1
  try {
    const value = Number.parseFloat(localStorage.getItem("oc.settings.terminalFontScale"))
    return Number.isFinite(value) && value > 0 ? Math.min(1, Math.max(0.5, value)) : fallback
  } catch {
    return fallback
  }
}

const installStyle = () => {
  if (document.getElementById("oc-xterm-style")) return
  const style = document.createElement("style")
  style.id = "oc-xterm-style"
  style.textContent = css + `
    [data-oc-terminal-engine=xterm]{display:flex;flex-direction:column;justify-content:flex-end;min-height:0;overflow:hidden;touch-action:none;}
    .oc-terminal-frame{position:relative;flex:none;width:100%;overflow:hidden;touch-action:none;}
    .oc-terminal-frame .xterm{padding:0;line-height:normal;touch-action:none;}
    .oc-terminal-frame .xterm-screen{touch-action:none;}
    .oc-terminal-frame .xterm-helper-textarea{font-size:16px;}
    .oc-terminal-menu{position:fixed;z-index:1000;min-width:176px;padding:4px;border-radius:10px;background:var(--v2-background-bg-layer-01,#242424);box-shadow:0 10px 32px rgba(0,0,0,.35),0 0 0 .5px rgba(255,255,255,.12);color:var(--v2-text-text-base,#eee);font:13px/20px var(--font-family-sans,system-ui);user-select:none;}
    .oc-terminal-menu button{display:flex;width:100%;min-height:36px;align-items:center;border:0;border-radius:6px;background:transparent;color:inherit;padding:6px 10px;font:inherit;text-align:left;}
    .oc-terminal-menu button:active,.oc-terminal-menu button:hover{background:rgba(255,255,255,.08);}
    .oc-terminal-menu button:disabled{opacity:.42;}
    @media (max-width: 767px) {
      .oc-terminal-frame .xterm .xterm-scrollable-element > .scrollbar.vertical > .slider {
        width: ${MOBILE_SCROLLBAR_THUMB_WIDTH}px !important;
        left: ${XTERM_SCROLLBAR_WIDTH - MOBILE_SCROLLBAR_THUMB_WIDTH}px !important;
      }
    }
  `
  document.head.appendChild(style)
}

// A blank row is still *visible* when a program painted it: ANSI background
// colour, inverse video, underline and strikethrough all render on empty
// cells, so a text-only check crops colored blocks (a selected row, a progress
// bar's empty tail, a highlighted prompt) out of the frame. Read them through
// the public buffer cell API — no renderer internals — and reuse one cell
// object, since layoutFrame() runs on every parsed write.
const lineIsPainted = (line, columns, scratch) => {
  if (!line) return false
  if (line.translateToString(true).length) return true
  // `length` is not trimmed after a resize, so it can exceed the grid.
  for (let x = 0; x < Math.min(line.length, columns); x++) {
    const cell = line.getCell(x, scratch)
    if (!cell) continue
    // 0 === default background; palette and RGB backgrounds are both painted.
    if (cell.getBgColorMode() !== 0) return true
    if (cell.isInverse() || cell.isUnderline() || cell.isStrikethrough()) return true
  }
  return false
}

// Preserve the API consumed by the bundled application; VT parsing, rendering,
// IME composition and serialization all use the pinned xterm implementation.
export class Terminal extends Xterm {
  constructor(options = {}) {
    const { ghostty, colorScheme, ...rest } = options
    const defined = Object.fromEntries(Object.entries(rest).filter(([, value]) => value !== undefined))
    super({ ...defined, cols: defined.cols || 80, rows: defined.rows || 24, fontSize: (rest.fontSize || 14) * scale(), allowProposedApi: true })
    this.baseFontSize = rest.fontSize || 14
    window.__ocTerminalTest?.instances.push(this)
    this.mobileCleanups = []
    const bufferChange = this.buffer.onBufferChange(() => this.clearResizeAnchor())
    this.mobileCleanups.push(() => bufferChange.dispose())
    this.mobileDisposed = false
    this.fitFrame = 0
    this.fitSettleFrame = 0
    this.fittedWidth = 0
    this.flingFrame = 0
    this.gesture = undefined
    this.scrollRemainder = 0
    this.suppressClickUntil = 0
    this.wasmTerm = { getMode: (mode) => this.getMode(mode) }
  }

  get onKey() {
    return (listener) => super.onKey((event) => listener({ ...event, key: event.domEvent.key }))
  }

  attachCustomKeyEventHandler(handler) {
    super.attachCustomKeyEventHandler((event) => {
      if (event.isComposing || event.keyCode === 229) return true
      return event.type !== "keydown" || !handler(event)
    })
  }

  setOption(key, value) {
    if (key === "colorScheme" || key === "ghostty") return
    if (key === "fontSize") this.baseFontSize = value
    this.options[key] = key === "fontSize" ? value * scale() : value
    this.scheduleFit()
  }

  // Persisted Ghostty positions count backward from the newest output. Keep
  // that contract while the xterm buffer itself uses absolute line numbers.
  getViewportY() {
    const buffer = this.buffer.active
    return buffer.baseY - (this.resizeAnchor?.line ?? buffer.viewportY)
  }

  scrollToLine(offset) {
    this.clearResizeAnchor()
    this.scrollToBufferLine(this.buffer.active.baseY - offset)
  }

  scrollToBottom() {
    this.clearResizeAnchor()
    this.scrollToBufferLine(this.buffer.active.baseY)
  }

  scrollToBufferLine(line) {
    // xterm 6's scrollToLine converts an absolute row to a relative pixel
    // delta using ydisp, which can disagree with the viewport after resize.
    // Normalize at the top, then seek with public scrollLines. Both operations
    // are synchronous, so the intermediate top position is never painted.
    super.scrollLines(-Number.MAX_SAFE_INTEGER)
    super.scrollLines(Math.max(0, line))
  }

  scrollLines(lines) {
    this.clearResizeAnchor()
    super.scrollLines(lines)
  }

  clearResizeAnchor() {
    cancelAnimationFrame(this.viewportFrame)
    this.resizeAnchor?.dispose()
    this.resizeAnchor = undefined
  }

  resize(cols, rows) {
    const buffer = this.buffer.active
    const readingHistory = buffer.type === "normal" && buffer.viewportY < buffer.baseY
    // xterm adjusts ydisp when rows change. A public marker follows the same
    // content through width reflow, so the reading line stays at the top.
    const anchor = this.resizeAnchor || (readingHistory
      ? this.registerMarker(buffer.viewportY - buffer.baseY - buffer.cursorY)
      : undefined)
    this.resizeAnchor = anchor
    cancelAnimationFrame(this.viewportFrame)
    super.resize(cols, rows)
    // The grid is now the server's canonical size. A resize can leave it
    // scrolled sideways, so put it back to the left edge.
    this.resetHorizontalScroll()
    if (!anchor) {
      this.layoutFrame()
      return
    }
    // xterm 6 synchronizes its pixel viewport during the next render. Calling
    // scrollToLine before that sync computes a delta against stale pixels.
    this.viewportFrame = requestAnimationFrame(() => {
      if (!anchor.isDisposed) this.scrollToBufferLine(anchor.line)
      this.clearResizeAnchor()
      this.layoutFrame()
    })
  }

  getMode(mode) {
    const modes = this.modes
    if (mode === 1) return modes.applicationCursorKeysMode
    if (mode === 66) return modes.applicationKeypadMode
    if (mode === 2004) return modes.bracketedPasteMode
    if (mode === 1004) return modes.sendFocusMode
    if (mode === 1047 || mode === 1049) return this.buffer.active.type === "alternate"
    if (mode === 1000) return modes.mouseTrackingMode !== "none"
    return false
  }

  loadAddon(addon) {
    if (typeof addon.serialize !== "function") return super.loadAddon(addon)
    const serializer = new SerializeAddon()
    super.loadAddon(serializer)
    addon.serialize = (options) => serializer.serialize(options)
    // The application owns disposal of its serializer; xterm owns its replacement.
    addon.activate(this)
  }

  open(container) {
    installStyle()
    this.mobileContainer = container
    container.dataset.ocTerminalEngine = "xterm"
    container._ocTerminal = this
    const frame = document.createElement("div")
    frame.className = "oc-terminal-frame"
    frame.style.height = "100%"
    container.appendChild(frame)
    this.mobileFrame = frame
    super.open(frame)
    this.textarea.setAttribute("autocapitalize", "off")
    this.textarea.setAttribute("autocomplete", "off")
    this.textarea.spellcheck = false
    const listen = (target, type, callback, options) => {
      target.addEventListener(type, callback, options)
      this.mobileCleanups.push(() => target.removeEventListener(type, callback, options))
    }
    const stop = (event) => {
      event.preventDefault()
      event.stopImmediatePropagation()
    }
    const closeMenu = () => {
      this.actionMenu?.remove()
      this.actionMenu = undefined
    }
    const nativeClipboard = () => window.__ocAndroidClipboard
    const writeClipboard = async (text) => {
      const bridge = nativeClipboard()
      if (bridge) return bridge.write(text)
      if (navigator.clipboard?.writeText) return navigator.clipboard.writeText(text)
    }
    const readClipboard = async () => {
      const bridge = nativeClipboard()
      if (bridge) return bridge.read()
      return navigator.clipboard?.readText?.() ?? ""
    }
    const cellAt = (x, y) => {
      const screen = this.element?.querySelector(".xterm-screen")
      const rect = screen?.getBoundingClientRect()
      const width = rect?.width || 1
      const cellWidth = width / this.cols
      const cellHeight = this.cellHeight()
      const col = Math.floor((x - (rect?.left ?? 0)) / cellWidth)
      const row = Math.floor((y - (rect?.top ?? 0)) / cellHeight)
      return {
        col: Math.max(0, Math.min(this.cols - 1, col)),
        row: Math.max(0, Math.min(this.rows - 1, row)),
      }
    }
    const selectionRange = (anchor, target) => {
      const first = anchor.row * this.cols + anchor.col
      const last = target.row * this.cols + target.col
      const start = Math.min(first, last)
      const end = Math.max(first, last)
      return { col: start % this.cols, row: Math.floor(start / this.cols), length: end - start + 1 }
    }
    const selectBetween = (anchor, target) => {
      const range = selectionRange(anchor, target)
      this.select(range.col, range.row, range.length)
    }
    const menuLabels = () => navigator.language?.toLowerCase().startsWith("zh")
      ? { copy: "复制", paste: "粘贴", selectAll: "全选", quote: "引用", clear: "清除选择" }
      : { copy: "Copy", paste: "Paste", selectAll: "Select all", quote: "Quote", clear: "Clear selection" }
    const showMenu = (x, y) => {
      closeMenu()
      const labels = menuLabels()
      const menu = document.createElement("div")
      menu.className = "oc-terminal-menu"
      menu.setAttribute("role", "menu")
      menu.addEventListener("pointerdown", (event) => event.stopPropagation())
      const item = (label, enabled, action) => {
        const button = document.createElement("button")
        button.type = "button"
        button.textContent = label
        button.disabled = !enabled
        button.addEventListener("click", () => {
          closeMenu()
          action()
        })
        menu.appendChild(button)
      }
      item(labels.copy, this.hasSelection(), () => void writeClipboard(this.getSelection()))
      item(labels.paste, true, () => void readClipboard().then((text) => text && this.paste(text)))
      item(labels.selectAll, true, () => this.selectAll())
      const quote = () => document.querySelector('[data-component="terminal-quote"] button:not([disabled])')
      item(labels.quote, !!quote(), () => quote()?.click())
      item(labels.clear, this.hasSelection(), () => this.clearSelection())
      document.body.appendChild(menu)
      const bounds = menu.getBoundingClientRect()
      menu.style.left = Math.max(8, Math.min(x, window.innerWidth - bounds.width - 8)) + "px"
      menu.style.top = Math.max(8, Math.min(y, window.innerHeight - bounds.height - 8)) + "px"
      this.actionMenu = menu
    }
    listen(document, "pointerdown", (event) => {
      if (!(event.target instanceof Node) || !this.actionMenu?.contains(event.target)) closeMenu()
    }, true)
    listen(window, "blur", closeMenu)
    const end = (event, canceled) => {
      const gesture = this.gesture
      if (!gesture || gesture.id !== event.pointerId) return
      stop(event)
      clearTimeout(gesture.menuTimer)
      clearTimeout(gesture.selectionTimer)
      this.gesture = undefined
      if (container.hasPointerCapture(event.pointerId)) container.releasePointerCapture(event.pointerId)
      if (gesture.selecting) {
        this.suppressClickUntil = performance.now() + 500
        if (this.hasSelection()) showMenu(event.clientX, event.clientY - 12)
        return
      }
      if (gesture.dragging) {
        this.suppressClickUntil = performance.now() + 500
        gesture.samples.push({ time: event.timeStamp, y: event.clientY })
        const recent = gesture.samples.filter((sample) => event.timeStamp - sample.time <= 100)
        const first = recent[0]
        if (!canceled && first && event.timeStamp > first.time) {
          this.fling((first.y - event.clientY) / (event.timeStamp - first.time))
        }
        // A scroll must not open the keyboard, and it must not close it either: the
        // gesture restores only the focus it found. Runs during the trusted release
        // gesture, like a tap, so Android keeps accepting the IME focus request.
        if (!canceled && gesture.hadFocus) this.textarea.focus({ preventScroll: true })
        return
      }
      if (!canceled) {
        // This executes during the trusted release gesture, allowing Android IME.
        this.textarea.focus({ preventScroll: true })
      }
    }
    listen(container, "pointerdown", (event) => {
      if (event.pointerType !== "touch" && event.pointerType !== "pen") return
      stop(event)
      this.stopFling()
      if (this.gesture || !event.isPrimary) {
        this.gesture = undefined
        return
      }
      // The capture listener stops xterm's own pointer handler so the page cannot pan,
      // which also stops the upstream wrapper from focusing the textarea. Focus is not
      // taken here — a drag would then summon the keyboard — and what the gesture found
      // is remembered instead: a scroll that started with the keyboard open keeps it
      // (see the drag branch above), while taps still focus on release.
      const hadFocus = container.contains(document.activeElement)
      this.scrollRemainder = 0
      this.gesture = { id: event.pointerId, startX: event.clientX, startY: event.clientY, lastY: event.clientY, dragging: false, hadFocus, samples: [{ time: event.timeStamp, y: event.clientY }] }
      if (this.hasSelection()) {
        this.gesture.menuTimer = setTimeout(() => {
          if (this.gesture?.id === event.pointerId && !this.gesture.dragging) showMenu(event.clientX, event.clientY - 12)
        }, 520)
      } else {
        this.gesture.selectionTimer = setTimeout(() => {
          const current = this.gesture
          if (current?.id !== event.pointerId || current.dragging) return
          current.selecting = true
          current.anchor = cellAt(event.clientX, event.clientY)
          this.clearSelection()
          this.select(current.anchor.col, current.anchor.row, 1)
        }, 350)
      }
      container.setPointerCapture(event.pointerId)
    }, { capture: true, passive: false })
    listen(container, "pointermove", (event) => {
      const gesture = this.gesture
      if (!gesture || gesture.id !== event.pointerId) return
      stop(event)
      if (!gesture.dragging && Math.hypot(event.clientX - gesture.startX, event.clientY - gesture.startY) < 6) return
      gesture.dragging = true
      clearTimeout(gesture.menuTimer)
      clearTimeout(gesture.selectionTimer)
      closeMenu()
      if (gesture.selecting) {
        selectBetween(gesture.anchor, cellAt(event.clientX, event.clientY))
        return
      }
      this.scrollPixels(gesture.lastY - event.clientY)
      gesture.lastY = event.clientY
      gesture.samples.push({ time: event.timeStamp, y: event.clientY })
      gesture.samples = gesture.samples.filter((sample) => event.timeStamp - sample.time <= 120)
    }, { capture: true, passive: false })
    listen(container, "pointerup", (event) => end(event, false), { capture: true, passive: false })
    listen(container, "pointercancel", (event) => end(event, true), { capture: true, passive: false })
    listen(container, "lostpointercapture", () => { this.gesture = undefined }, true)
    listen(container, "click", (event) => {
      if (performance.now() < this.suppressClickUntil) stop(event)
    }, true)
    listen(container, "touchstart", (event) => {
      if (event.touches.length > 1) {
        if (this.gesture) {
          clearTimeout(this.gesture.menuTimer)
          clearTimeout(this.gesture.selectionTimer)
        }
        this.gesture = undefined
        this.stopFling()
      }
      // Prevent xterm's built-in touch handler and browser page panning.
      event.preventDefault()
      event.stopImmediatePropagation()
    }, { capture: true, passive: false })
    listen(container, "touchmove", stop, { capture: true, passive: false })
    listen(container, "touchend", stop, { capture: true, passive: false })
    listen(window, "resize", () => this.scheduleFit())
    listen(window, "oc:insets", () => this.scheduleFit())
    if (window.visualViewport) {
      listen(window.visualViewport, "resize", () => this.scheduleFit())
      listen(window.visualViewport, "scroll", () => this.scheduleFit())
    }
    // The grid is measured in pixels, so a webfont that lands after the first
    // fit — or a page restored from bfcache, or a tab shown again — leaves
    // stale cell metrics and a PTY that is the wrong size until something
    // else resizes. Re-measure on every signal that layout may have changed.
    const fonts = document.fonts
    if (fonts) {
      const fitAfterFonts = () => {
        if (this.mobileDisposed) return
        // fit() reads cached cell metrics. xterm does not watch FontFaceSet,
        // so trigger its public font-size option observer before fitting.
        // Both updates are synchronous; no intermediate size is painted.
        const fontSize = this.options.fontSize
        this.options.fontSize = fontSize + 0.01
        this.options.fontSize = fontSize
        this.scheduleFit()
      }
      fonts.ready?.then(fitAfterFonts, () => {})
      listen(fonts, "loadingdone", fitAfterFonts)
    }
    listen(document, "visibilitychange", () => {
      // Only when the terminal can actually be seen again; an unknown state
      // (older WebView) is treated as visible rather than ignored.
      if (document.visibilityState && document.visibilityState !== "visible") return
      this.scheduleFit()
    })
    listen(window, "pageshow", () => this.scheduleFit())
    listen(this.textarea, "focus", () => {
      // Deliberately no scrollToBottom(): tapping to open the keyboard must
      // not yank a user who is reading scrollback down to the newest line.
      // xterm keeps the viewport, and fit() only follows output when the
      // viewport was already pinned to the bottom.
      window.scrollTo(0, 0)
      this.scheduleFit()
    })
    listen(this.textarea, "blur", () => this.stopFling())
    this.mobileCleanups.push(() => this.onWriteParsedSubscription?.dispose())
    this.onWriteParsedSubscription = this.onWriteParsed(() => this.layoutFrame())
    this.layoutFrame()
  }

  cellHeight() {
    const screen = this.element?.querySelector(".xterm-screen")
    return screen?.getBoundingClientRect().height / this.rows || this.options.fontSize * this.options.lineHeight
  }

  layoutFrame() {
    if (!this.mobileFrame || !this.element) return
    const buffer = this.buffer.active
    // Anchor short shell output at the bottom without altering cursor addresses
    // or PTY dimensions. Full screens and scrollback retain the entire grid.
    let used = this.rows
    if (buffer.type === "normal" && buffer.baseY === 0) {
      used = buffer.cursorY + 1
      // One reusable cell object keeps the decoration scan allocation-free
      // (public buffer API only — no renderer internals).
      const scratch = buffer.getNullCell?.()
      for (let row = this.rows - 1; row >= used; row--) {
        if (lineIsPainted(buffer.getLine(row), this.cols, scratch)) {
          used = row + 1
          break
        }
      }
    }
    this.mobileFrame.style.height = Math.ceil(Math.min(this.rows, used) * this.cellHeight()) + "px"
  }

  scheduleFit() {
    // The SPA's first explicit fit follows snapshot write + viewport restore.
    // Font/resize observers must not change the saved grid before that point.
    if (this.mobileDisposed || !this.mobileLayoutReady) return
    // Last-wins, not first-wins. A panel transition (the right sidebar opening
    // or closing) resizes the container on every animation frame, so several
    // notifications arrive before the pending frame runs. Keeping the *first*
    // frame fits the grid against a mid-animation width and then drops every
    // later width — including the final one — so the grid keeps a stale column
    // count while the container has already moved on. The terminal then paints
    // shifted: the text is cut at the left edge and a wide empty gutter shows
    // up next to the grid.
    if (this.fitFrame) cancelAnimationFrame(this.fitFrame)
    this.fitFrame = requestAnimationFrame(() => {
      this.fitFrame = 0
      if (this.mobileDisposed) return
      this.mobileFit?.fit()
      // The transition is usually still running when the frame above lands.
      // Settle once more so the grid follows the container to its final width.
      this.scheduleFitSettle()
    })
  }

  // One extra fit, one frame later, and only when the container actually moved
  // since the fit that armed it. The width check is what stops the chain: a
  // settled container ends the settle pass instead of refitting forever.
  scheduleFitSettle() {
    if (this.mobileDisposed || this.fitSettleFrame) return
    this.fitSettleFrame = requestAnimationFrame(() => {
      this.fitSettleFrame = 0
      if (this.mobileDisposed) return
      const width = this.mobileContainer?.getBoundingClientRect?.().width ?? 0
      if (!width || Math.abs(width - this.fittedWidth) < 0.5) return
      this.scheduleFit()
    })
  }

  // xterm 6 keeps the horizontal scroll of the grid in the native scrollLeft of
  // `.xterm-scrollable-element` (it mirrors its scroll state onto that node).
  // A refit does not reset that offset, so a grid that is wider than its
  // container stays painted sideways: the left edge of the text is cut off
  // (visible while moving the cursor vertically in Vim) and the grid no longer
  // starts at the left edge of the terminal. Reset it after every fit.
  resetHorizontalScroll() {
    const element = this.element
    if (!element) return
    const scrollable = element.querySelector(".xterm-scrollable-element")
    if (scrollable && scrollable.scrollLeft) scrollable.scrollLeft = 0
  }

  scrollPixels(pixels) {
    this.scrollRemainder += pixels / this.cellHeight()
    const lines = Math.trunc(this.scrollRemainder)
    if (!lines) return
    const before = this.buffer.active.viewportY
    // Public buffer scrolling bypasses terminal mouse reporting entirely.
    this.scrollLines(lines)
    this.scrollRemainder -= lines
    if (before === this.buffer.active.viewportY) {
      this.scrollRemainder = 0
      this.stopFling()
    }
  }

  fling(velocity) {
    if (Math.abs(velocity) < 0.04) return
    let previous = performance.now()
    const start = previous
    const tick = (now) => {
      this.flingFrame = 0
      const elapsed = Math.min(48, now - previous)
      previous = now
      const before = this.buffer.active.viewportY
      this.scrollPixels(velocity * elapsed)
      velocity *= Math.pow(0.94, elapsed / 16)
      if (before === this.buffer.active.viewportY && Math.abs(velocity * elapsed) >= this.cellHeight()) return
      if (Math.abs(velocity) < 0.015 || now - start >= 900 || this.gesture) return
      this.flingFrame = requestAnimationFrame(tick)
    }
    this.flingFrame = requestAnimationFrame(tick)
  }

  stopFling() {
    cancelAnimationFrame(this.flingFrame)
    this.flingFrame = 0
  }

  dispose() {
    this.mobileDisposed = true
    this.actionMenu?.remove()
    this.actionMenu = undefined
    this.clearResizeAnchor()
    this.stopFling()
    cancelAnimationFrame(this.fitFrame)
    cancelAnimationFrame(this.fitSettleFrame)
    this.fitSettleFrame = 0
    for (const cleanup of this.mobileCleanups) cleanup()
    this.mobileCleanups = []
    if (this.mobileContainer?._ocTerminal === this) delete this.mobileContainer._ocTerminal
    super.dispose()
    this.mobileFrame?.remove()
  }
}

export class FitAddon extends XtermFit {
  activate(terminal) {
    super.activate(terminal)
    this.mobileTerminal = terminal
    terminal.mobileFit = this
  }

  // Upstream asks for the grid it wants and lets the server decide the canonical
  // size; it never calls `fit()`, which would resize the emulator locally. The
  // measurement therefore also carries the local layout work: the frame height,
  // the follow-to-bottom state and the horizontal scroll reset.
  proposeDimensions() {
    const frame = this.mobileTerminal?.mobileFrame
    if (!frame) return super.proposeDimensions()
    const previous = frame.style.height
    frame.style.height = "100%"
    const dimensions = super.proposeDimensions()
    frame.style.height = previous
    this.applyLayout()
    return dimensions
  }

  // The emulator only ever takes the server's canonical size, so a local fit
  // refreshes the layout and never resizes the grid.
  fit() {
    this.applyLayout()
  }

  applyLayout() {
    const terminal = this.mobileTerminal
    if (!terminal?.element || !terminal.mobileContainer?.isConnected) return
    // A hidden / not-yet-laid-out container measures 0x0. Laying out against it
    // would size the grid for a 1x1 pane, so wait until the terminal is
    // genuinely visible again.
    const rect = terminal.mobileContainer.getBoundingClientRect?.()
    if (!rect || rect.width <= 0 || rect.height <= 0) return
    terminal.mobileLayoutReady = true
    const fontSize = terminal.baseFontSize * scale()
    if (terminal.options.fontSize !== fontSize) terminal.options.fontSize = fontSize
    const buffer = terminal.buffer.active
    const follow = !terminal.resizeAnchor && buffer.viewportY >= buffer.baseY
    if (follow) terminal.scrollToBottom()
    terminal.layoutFrame()
    // Remember the width this grid was laid out against, so the settle pass can
    // tell whether the container moved again while the panel was animating.
    terminal.fittedWidth = rect.width
    // A refit can leave the grid scrolled sideways; put it back to the left
    // edge so the text is not painted shifted.
    terminal.resetHorizontalScroll()
  }

  observeResize() {
    if (this.observer) return
    this.observer = new ResizeObserver(() => this.mobileTerminal?.scheduleFit())
    this.observer.observe(this.mobileTerminal.mobileContainer)
  }

  dispose() {
    this.observer?.disconnect()
    super.dispose()
  }
}

export const Ghostty = { load: async () => ({}) }
export const init = async () => ({})
