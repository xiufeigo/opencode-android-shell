let closeNavigation: (() => void) | undefined

export function registerAndroidEditingNavigation(close: () => void) {
  closeNavigation = close

  return () => {
    if (closeNavigation === close) closeNavigation = undefined
  }
}

export async function prepareAndroidEditing() {
  closeNavigation?.()

  for (let attempt = 0; attempt < 10 && document.querySelector("main")?.inert; attempt++) {
    await new Promise((resolve) => requestAnimationFrame(resolve))
  }
  if (document.querySelector("main")?.inert) throw new Error("The editor is unavailable while navigation is open")
}
