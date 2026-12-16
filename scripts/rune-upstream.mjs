import { spawnSync } from "node:child_process"
import { existsSync, readdirSync } from "node:fs"
import { join } from "node:path"

export function runGit(args, { cwd } = {}) {
  const result = spawnSync("git", args, { cwd, encoding: "utf8" })
  if (result.error) throw new Error(`git ${args[0]} failed to start: ${result.error.message}`)
  if (result.status !== 0) {
    throw new Error(`git ${args.join(" ")} failed (${result.status}): ${(result.stderr || result.stdout || "").trim()}`)
  }
  return (result.stdout || "").trim()
}

export function checkoutState(dir) {
  const head = runGit(["-C", dir, "rev-parse", "HEAD"])
  const dirty = runGit(["-C", dir, "status", "--porcelain"])
  return { head, dirty: dirty.length > 0 }
}

export function ensurePinnedCheckout({ dir, cloneUrl, commit, workspace }) {
  const git = (...args) => runGit(["-C", dir, ...args])
  const fresh = !existsSync(join(dir, ".git"))
  if (fresh) {
    if (existsSync(dir) && readdirSync(dir).length) {
      throw new Error(`refusing to reuse ${dir}: it exists but is not a git checkout`)
    }
    runGit(["init", "-q", dir])
    git("remote", "add", "origin", cloneUrl)
  } else if (git("status", "--porcelain")) {
    throw new Error(`refusing to reuse ${dir}: checkout is dirty`)
  }

  // An interrupted initial fetch can leave an empty repository without HEAD.
  const head = git("rev-parse", "--revs-only", "HEAD")
  if (head !== commit) {
    if (git("remote", "get-url", "origin") !== cloneUrl) {
      throw new Error(`different upstream in ${dir}, use a fresh --cache directory`)
    }
    git("fetch", "--no-tags", "--depth=1", "--filter=blob:none", "origin", commit)
    if (!head) git("sparse-checkout", "set", "--no-cone", `/${workspace}/`)
    git("-c", "core.autocrlf=false", "checkout", "--detach", commit)
  }
  const state = checkoutState(dir)
  if (state.head !== commit || state.dirty) throw new Error(`expected a clean checkout at ${commit} in ${dir}`)
  const root = join(dir, workspace)
  if (!existsSync(join(root, "Cargo.toml"))) throw new Error(`missing Rune workspace in ${root}`)
  return root
}

function listPatches(dir) {
  if (!existsSync(dir)) return []
  return readdirSync(dir)
    .filter((name) => name.endsWith(".patch"))
    .sort()
    .map((name) => join(dir, name))
}

export function patchSeries(dir) {
  return [...listPatches(join(dir, "..", "rune-common")), ...listPatches(dir)]
}

// git apply from a subdirectory can silently skip paths outside that prefix.
// Keep patches relative to the Rust workspace and apply from the repository root.
function apply(dir, workspace, patch, reverse = false) {
  const args = ["-C", dir, "-c", "core.autocrlf=false", "apply", `--directory=${workspace}`]
  if (reverse) args.push("-R")
  if (process.platform === "win32") args.push("--ignore-whitespace")
  runGit([...args, patch])
}

export function reversePatchSeries(dir, workspace, applied) {
  const failures = []
  for (const patch of [...applied].reverse()) {
    try {
      apply(dir, workspace, patch, true)
    } catch (error) {
      failures.push(error.message)
    }
  }
  if (failures.length) throw new Error(`failed to restore upstream checkout: ${failures.join("\n")}`)
}

export function applyPatchSeries(dir, workspace, patches) {
  const applied = []
  try {
    for (const patch of patches) {
      apply(dir, workspace, patch)
      applied.push(patch)
    }
  } catch (error) {
    reversePatchSeries(dir, workspace, applied)
    throw error
  }
  return applied
}
