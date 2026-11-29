import { createSignal } from "solid-js"
import type { DesktopMenuAction } from "@/shell/commands/desktop-menu"
import { prepareAndroidEditing } from "./android-editing"

type NativeRequest = <T = unknown>(method: string, payload?: Record<string, unknown>) => Promise<T>
const ZOOM_STEP = 0.2
const ZOOM_MIN = 0.5
const ZOOM_MAX = 2
const actions = new Set<DesktopMenuAction>([
  "edit.undo", "edit.redo", "edit.cut", "edit.copy", "edit.paste", "edit.delete", "edit.selectAll",
  "view.reload", "view.resetZoom", "view.zoomIn", "view.zoomOut", "view.toggleFullscreen",
  "window.close", "window.minimize",
])

/** Host actions used by the official application menu; unsupported desktop actions stay disabled. */
export function createAndroidMenu(request: NativeRequest) {
  const [zoom, setZoom] = createSignal(1)
  const edit = (command: string, text?: string) => {
    if (!document.execCommand(command, false, text)) throw new Error(`Cannot execute editing command: ${command}`)
  }
  type EditorSnapshot = {
    field: HTMLElement
    input: HTMLInputElement | HTMLTextAreaElement | undefined
    start: number | null | undefined
    end: number | null | undefined
    content: string | null
    range: Range | undefined
    text: string
  }

  let lastEditor: EditorSnapshot | undefined

  const captureEditor = () => {
    const target = document.activeElement
    if (!(target instanceof HTMLElement)) return
    const input =
      target instanceof HTMLInputElement || target instanceof HTMLTextAreaElement
        ? target
        : target.closest('[contenteditable="true"]') instanceof HTMLElement
          ? undefined
          : null
    if (input === null) return
    const field = input ?? target.closest('[contenteditable="true"]')
    if (!(field instanceof HTMLElement)) return
    const selection = window.getSelection()
    const range =
      !input && selection?.rangeCount && field.contains(selection.anchorNode)
        ? selection.getRangeAt(0).cloneRange()
        : undefined
    if (!input && !range) return
    lastEditor = {
      field,
      input,
      start: input?.selectionStart,
      end: input?.selectionEnd,
      content: input ? input.value : field.textContent,
      range,
      text: input ? input.value.slice(input.selectionStart ?? 0, input.selectionEnd ?? 0) : (selection?.toString() ?? ""),
    }
  }

  if (typeof document !== "undefined") {
    document.addEventListener("selectionchange", captureEditor)
    document.addEventListener("select", captureEditor, true)
    document.addEventListener("keyup", captureEditor, true)
    document.addEventListener("pointerup", captureEditor, true)
    document.addEventListener("focusin", captureEditor, true)
  }

  const restoreEditor = () => {
    const snapshot = lastEditor
    if (!snapshot) throw new Error("No focused editor")
    const { field, input, start, end, content, range } = snapshot
    if (!field.isConnected || (input ? input.value : field.textContent) !== content)
      throw new Error("The editor changed while waiting for the clipboard")
    field.focus({ preventScroll: true })
    if (input && start !== null && start !== undefined && end !== null && end !== undefined)
      input.setSelectionRange(start, end)
    if (!input) {
      if (!range || !field.contains(range.startContainer) || !field.contains(range.endContainer))
        throw new Error("The editor selection changed while waiting for the clipboard")
      const current = window.getSelection()
      current?.removeAllRanges()
      current?.addRange(range)
    }
    return snapshot
  }

  const editing = async () => {
    await prepareAndroidEditing()
    return restoreEditor()
  }
  return {
    androidMenuActionEnabled: (action: DesktopMenuAction) => actions.has(action),
    webviewZoom: zoom,
    async runDesktopMenuAction(action: DesktopMenuAction) {
      if (!actions.has(action)) throw new Error(`Unsupported Android menu action: ${action}`)
      if (action === "view.reload") { location.reload(); return }
      if (action === "view.resetZoom" || action === "view.zoomIn" || action === "view.zoomOut") {
        const next = action === "view.resetZoom" ? 1 : Math.round((zoom() + (action === "view.zoomIn" ? ZOOM_STEP : -ZOOM_STEP)) * 10) / 10
        setZoom(Math.max(ZOOM_MIN, Math.min(ZOOM_MAX, next)))
        document.documentElement.style.zoom = String(zoom())
        return
      }
      if (!action.startsWith("edit.")) { await request("menuAction", { action }); return }
      if (action === "edit.paste") {
        await editing()
        const text = await request<string>("readClipboardText")
        restoreEditor()
        edit("insertText", text)
        return
      }
      if (action === "edit.copy" || action === "edit.cut") {
        const snapshot = await editing()
        const text = snapshot.input
          ? snapshot.input.value.slice(snapshot.input.selectionStart ?? 0, snapshot.input.selectionEnd ?? 0)
          : snapshot.text
        if (!text) throw new Error("Select text before copying or cutting")
        await request("writeClipboardText", { text })
        if (action === "edit.cut") {
          restoreEditor()
          edit("delete")
        }
        return
      }
      await editing()
      edit(action.slice("edit.".length))
    },
  }
}
