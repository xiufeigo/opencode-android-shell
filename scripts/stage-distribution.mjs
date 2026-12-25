import fs from "node:fs/promises"
import path from "node:path"

const root = path.resolve(import.meta.dirname, "..")
const output = path.join(root, "dist/stage")
const pkg = JSON.parse(await fs.readFile(path.join(root, "plugins/server-browser/package.json"), "utf8"))
const plugin = path.join(output, `opencode-server-browser-${pkg.version}`)

if (path.dirname(plugin) !== output) throw new Error("Distribution target escaped its staging directory")
await fs.rm(output, { recursive: true, force: true })
await fs.mkdir(plugin, { recursive: true })
for (const name of ["dist", "package.json", "package-lock.json", "server.js", "install.mjs", "README.md"]) {
  await fs.cp(path.join(root, "plugins/server-browser", name), path.join(plugin, name), { recursive: true })
}
await fs.copyFile(path.join(root, "LICENSE"), path.join(plugin, "LICENSE"))
console.log(`Staged ${path.basename(plugin)}`)
