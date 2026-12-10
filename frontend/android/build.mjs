import fs from "node:fs/promises"
import path from "node:path"
import { fileURLToPath } from "node:url"
import { execFileSync, spawn, spawnSync } from "node:child_process"
import { createHash } from "node:crypto"
import { applyAndroidSources } from "./sources.mjs"

const here = path.dirname(fileURLToPath(import.meta.url))
const root = path.resolve(here, "../..")
const pin = JSON.parse(await fs.readFile(path.join(here, "upstream.json"), "utf8"))
const bun = process.env.BUN_BINARY ?? "bun"
const bunVersion = execFileSync(bun, ["--version"], { encoding: "utf8" }).trim()
if (bunVersion !== pin.bun) throw new Error(`Bun ${pin.bun} is required; found ${bunVersion}. Set BUN_BINARY to the pinned executable.`)
// Different upstream or patch inputs must never reuse a checkout with obsolete generated sources.
const sourceHash = createHash("sha256").update(pin.commit)
for (const name of ["upstream.patch", "ui.patch", "sources.mjs"]) {
  sourceHash.update(name).update(await fs.readFile(path.join(here, name)))
}
const checkout = path.join(root, "_scratch_root/desktop-parity", `checkout-${sourceHash.digest("hex").slice(0, 12)}`)
const target = process.argv.includes("--web") ? "web" : "android"
const assets = path.join(root, target === "android" ? "webapp/src/main/assets/www/ui" : "frontend/web/dist")
// 2.2.0 split more packages out of session-ui; patchmark must stay in the sparse
// checkout or the workspace graph cannot be resolved.
const workspaces = ["app", "gui-plugins", "ui", "client", "schema", "util", "session-ui", "plugin-browser", "protocol", "plugin", "script", "httpapi-codegen", "theme", "ai", "http-recorder", "patchmark"]

async function run(command, args, cwd = checkout, env = {}) {
  console.log(`[android-ui] ${command} ${args.join(" ")}`)
  await new Promise((resolve, reject) => {
    const child = spawn(command, args, { cwd, stdio: "inherit", env: { ...process.env, ...env } })
    child.on("error", reject)
    child.on("exit", code => code === 0 ? resolve() : reject(new Error(`${command} exited with ${code}`)))
  })
}

await fs.mkdir(checkout, { recursive: true })
try { await fs.access(path.join(checkout, ".git")) } catch {
  await run("git", ["init"])
  await run("git", ["remote", "add", "origin", pin.repository])
  await run("git", ["config", "remote.origin.promisor", "true"])
  await run("git", ["config", "remote.origin.partialclonefilter", "blob:none"])
  await run("git", ["sparse-checkout", "init", "--cone"])
}
// This directory is a disposable build checkout, never the developer's reference
// repository. Restoring tracked source prevents patches accumulating on rebuild.
// Public files participate in asset hashes; Windows CRLF conversion would make
// the checked-in UI differ from the Linux CI build of the same commit.
await run("git", ["config", "--local", "core.autocrlf", "false"])
if (process.platform === "win32") await run("git", ["config", "--local", "core.longpaths", "true"])
// Tailwind scans available source, including packages added during an audit.
// Fix the input scope on every build so cached and fresh checkouts agree.
await run("git", ["sparse-checkout", "set", "patches", ...workspaces.map(name => `packages/${name}`), "packages/desktop/icons"])
// Reuse objects already present in disposable checkouts; GitHub is not needed for every rebuild.
if (spawnSync("git", ["cat-file", "-e", `${pin.commit}^{commit}`], { cwd: checkout, stdio: "ignore" }).status !== 0)
  await run("git", ["fetch", "--filter=blob:none", "--depth", "1", "origin", pin.commit])
await run("git", ["checkout", "--force", "--detach", pin.commit])
// An older checkout can retain CRLF files in Git's stat cache. Remove only
// files whose LF blobs were converted, then restore their original bytes.
// --eol reads blobs: scanning excluded workspaces would defeat partial clone.
const sourcePaths = [":(top,glob)*", "patches", ...workspaces.map(name => `packages/${name}`), "packages/desktop/icons"]
console.log("[android-ui] Verify checked-out source line endings")
const converted = execFileSync("git", ["ls-files", "--eol", "-z", "--", ...sourcePaths], { cwd: checkout, encoding: "utf8", maxBuffer: 256 * 1024 * 1024 })
  .split("\0").filter(row => /^i\/lf\s+w\/(crlf|mixed)\s/.test(row)).map(row => row.split("\t")[1])
for (const name of converted) {
  const filename = path.resolve(checkout, name)
  if (!filename.startsWith(checkout + path.sep)) throw new Error("Source path escapes build checkout")
  await fs.unlink(filename)
}
await run("git", ["checkout-index", "--force", "--all"])
const pkg = JSON.parse(await fs.readFile(path.join(checkout, "packages/app/package.json"), "utf8"))
if (pkg.version !== pin.version) throw new Error("Pinned OpenCode version does not match source")
await applyAndroidSources(checkout, here)
await run(bun, ["install", "--frozen-lockfile", "--ignore-scripts", "--filter", "@opencode/app"])
// Filtered install does not bring in the root devDependency @types/mime-types, which
// packages/util/src/fs-util.ts needs when gui-plugins is typechecked (still true on v2.5.1).
const rootPkg = JSON.parse(await fs.readFile(path.join(checkout, "package.json"), "utf8"))
const mimeTypes = rootPkg.devDependencies?.["@types/mime-types"]
if (typeof mimeTypes === "string" && !mimeTypes.startsWith("catalog:")) {
  const stage = path.join(checkout, ".android-types")
  await fs.rm(stage, { recursive: true, force: true })
  await fs.mkdir(stage, { recursive: true })
  await fs.writeFile(path.join(stage, "package.json"), JSON.stringify({ private: true }) + "\n")
  await run(bun, ["add", `--exact`, `@types/mime-types@${mimeTypes}`, "--ignore-scripts"], stage)
  await fs.mkdir(path.join(checkout, "node_modules/@types"), { recursive: true })
  await fs.cp(path.join(stage, "node_modules/@types/mime-types"), path.join(checkout, "node_modules/@types/mime-types"), { recursive: true })
}
await run(process.execPath, ["--test", path.join(here, "system-fonts.test.mjs")], root)
// 2.1.3+ runs app unit tests through Solid's hyperscript preload. TSX in the
// production graph (pairing, settings) has no Solid compiler pass under bun test.
await run(bun, ["test", "--conditions=solid", "--preload", "../ui/test/solid-jsx.ts", "--preload", "./happydom.ts", "src/settings/route.test.ts", "src/runtime/polyfills.test.ts", "src/session/session-panel-width.test.ts", "src/shell/titlebar/tab-groups.test.ts", "src/shell/state/mobile-navigation-machine.test.ts"], path.join(checkout, "packages/app"))
await run(bun, ["test", "--conditions=browser", "src/terminal/session-model.test.ts", "src/remote-browser"], path.join(checkout, "packages/gui-plugins"))
await run(bun, ["test", "--conditions=browser", "src/components/provider-icons/resolve.test.ts"], path.join(checkout, "packages/ui"))
// Upstream 2.1.3+ typecheck is `bun check --no-script -b`, which reads the nearest
// tsconfig and treats a bare extra argument as a source file. Android still
// typechecks the production project (tests and Storybook excluded).
await run(bun, ["check", "--no-script", "-b", "-p", "tsconfig.android.json"], path.join(checkout, "packages/app"))
await run(bun, ["check", "--no-script", "-b", "-p", "tsconfig.android.json"], path.join(checkout, "packages/gui-plugins"))
await run(bun, ["run", "build", "--base", "/", "--sourcemap", "false", "--logLevel", "warn"], path.join(checkout, "packages/app"), {
  VITE_OPENCODE_SERVER_MODE: "none",
  VITE_OPENCODE_PLATFORM: target,
  OPENCODE_CHANNEL: "prod",
})
const dist = path.join(checkout, "packages/app/dist")
// Only replace packaged assets after the complete source build succeeds.
await fs.rm(assets, { recursive: true, force: true })
await fs.cp(dist, assets, { recursive: true })
if (target === "android") await fs.rename(path.join(assets, "_assets"), path.join(assets, "oa"))
else await fs.copyFile(path.join(root, "webapp/src/main/assets/www/oc-terminal.js"), path.join(assets, "oc-terminal.js"))
await fs.writeFile(path.join(assets, "opencode-build.json"), JSON.stringify({ ...pin, platform: target }, null, 2) + "\n")
console.log(`${target} UI built from OpenCode ${pin.version} (${pin.commit})`)
