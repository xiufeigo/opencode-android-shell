import assert from "node:assert/strict"
import fs from "node:fs"
import path from "node:path"
import { execFileSync } from "node:child_process"
import { fileURLToPath } from "node:url"

const root = fileURLToPath(new URL("../", import.meta.url))
const args = process.argv.slice(2)
const checkout = path.resolve(process.env.ANDROID_UI_CHECKOUT || path.join(root, "_scratch_root/desktop-parity/checkout-67bc4e3dd727"))
const output = path.resolve(process.env.ANDROID_UI_PATCH_OUT || path.join(root, "frontend/android/ui.patch"))
const extraFiles = args.flatMap((arg, index) => arg === "--file" ? [args[index + 1]] : [])

if (!fs.existsSync(checkout)) throw new Error(`Android UI checkout does not exist: ${checkout}`)

function patchFiles(name) {
  const text = fs.readFileSync(path.join(root, "frontend/android", name), "utf8")
  return [...text.matchAll(/^diff --git a\/(.*?) b\/.*$/gm)].map((match) => match[1])
}

const files = [...new Set([...patchFiles("ui.patch"), ...extraFiles])]
// upstream.patch also edits files that ui.patch does not. Materialize those paths
// so the baseline apply has somewhere to land; only ui.patch paths are copied back.
const baseline = [...new Set([...files, ...patchFiles("upstream.patch")])]
const work = path.join(root, "_scratch_root/ui-patch-regeneration")
fs.rmSync(work, { recursive: true, force: true })
fs.mkdirSync(work, { recursive: true })

const git = (args, cwd = work, options = {}) => execFileSync("git", args, { cwd, encoding: "utf8", ...options })

for (const file of baseline) {
  let bytes
  try {
    bytes = execFileSync("git", ["-C", checkout, "show", `HEAD:${file}`], { encoding: null })
  } catch {
    continue
  }
  const target = path.join(work, file)
  if (!target.startsWith(work + path.sep)) throw new Error(`Patch path escapes regeneration root: ${file}`)
  fs.mkdirSync(path.dirname(target), { recursive: true })
  fs.writeFileSync(target, bytes)
}

// Initialize first. `git apply` inside a subdirectory of this repository otherwise
// resolves paths from the parent root and can skip the extracted tree entirely.
git(["init", "-q"])
git(["add", "-A"])
git(["-c", "user.name=Devin", "-c", "user.email=devin@localhost", "commit", "-q", "-m", "clean upstream"])
git(["apply", "--check", path.join(root, "frontend/android/upstream.patch")])
git(["apply", path.join(root, "frontend/android/upstream.patch")])
git(["add", "-A"])
const applied = git(["diff", "--cached", "--stat"])
assert.ok(applied.trim(), "upstream.patch did not change the UI patch baseline")
git(["-c", "user.name=Devin", "-c", "user.email=devin@localhost", "commit", "-q", "-m", "upstream android base"])

for (const file of files) {
  const source = path.join(checkout, file)
  const target = path.join(work, file)
  if (!target.startsWith(work + path.sep)) throw new Error(`Patch path escapes regeneration root: ${file}`)
  if (!fs.existsSync(source)) {
    fs.rmSync(target, { force: true })
    continue
  }
  fs.mkdirSync(path.dirname(target), { recursive: true })
  fs.copyFileSync(source, target)
}

git(["add", "-A"])
const diff = git(["diff", "--cached", "--src-prefix=a/", "--dst-prefix=b/", "--full-index"], work, { maxBuffer: 256 * 1024 * 1024 })
assert.ok(diff.trim(), "Regenerated UI patch would be empty")
fs.writeFileSync(output, diff)
console.log(`regenerated ${path.relative(root, output)} from ${files.length} tracked patch paths`)
