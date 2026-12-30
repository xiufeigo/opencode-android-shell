import test from "node:test"
import assert from "node:assert/strict"
import { execFileSync } from "node:child_process"
import fs from "node:fs"
import os from "node:os"
import path from "node:path"
import { fileURLToPath } from "node:url"
import {
  computeNextTag,
  formatUtc8Date,
  parseReleaseTag,
  parseVersionName,
  resolveVersion,
} from "./version.mjs"

const scriptPath = fileURLToPath(new URL("./version.mjs", import.meta.url))

test("parseVersionName accepts valid CalVer release and dev versions", () => {
  assert.deepEqual(parseVersionName("20261227.1"), {
    versionName: "20261227.1",
    versionCode: 26122701,
    year: 2026,
    month: 12,
    day: 27,
    seq: 1,
    isRelease: true,
  })
  assert.equal(parseVersionName("20261227.9").versionCode, 26122709)
  assert.equal(parseVersionName("20261227.10").versionCode, 26122710)
  assert.equal(parseVersionName("20261227.99").versionCode, 26122799)
  assert.equal(parseVersionName("20280229.1").versionCode, 28022901)

  assert.deepEqual(parseVersionName("20261227.0-dev"), {
    versionName: "20261227.0-dev",
    versionCode: 26122700,
    year: 2026,
    month: 12,
    day: 27,
    seq: 0,
    isRelease: false,
  })
  assert.equal(parseVersionName("20261227.0-dev.17a1f69").versionCode, 26122700)
})

test("parseVersionName rejects invalid formats and calendar dates", () => {
  for (const invalid of [
    "2.0.60",
    "v20261227.1",
    "20261227.0",
    "20261227.01",
    "20261227.100",
    "20260229.1",
    "20260230.1",
    "20261301.1",
    "2026127.1",
    "20261227",
    "19991231.1",
    "",
  ]) {
    assert.throws(() => parseVersionName(invalid), `expected rejection for "${invalid}"`)
  }
})

test("formatUtc8Date converts UTC timestamps across midnight in UTC+8", () => {
  assert.deepEqual(formatUtc8Date(new Date("2026-12-26T15:59:59Z")), {
    year: 2026,
    month: 12,
    day: 26,
    yyyymmdd: "20261226",
  })
  assert.deepEqual(formatUtc8Date(new Date("2026-12-26T16:30:00Z")), {
    year: 2026,
    month: 12,
    day: 27,
    yyyymmdd: "20261227",
  })
})

test("resolveVersion handles release tags, invalid tags, and dev builds", () => {
  for (const publish of [true, false]) {
    const resolved = resolveVersion({
      ref: "refs/tags/v20261227.1",
      sha: "17a1f69ab6802703aecdb1e1d1f7b5c0832980ea",
      publish,
    })
    assert.equal(resolved.tag, "v20261227.1")
    assert.equal(resolved.versionName, "20261227.1")
    assert.equal(resolved.versionCode, 26122701)
    assert.equal(resolved.isRelease, true)
  }

  for (const badTag of ["20261227.1", "v2.0.61", "v20260229.1", "v20261227.01", "v20261227.0"]) {
    assert.throws(
      () => resolveVersion({ ref: `refs/tags/${badTag}`, publish: false }),
      `expected rejection for tag "${badTag}"`,
    )
    assert.throws(() => parseReleaseTag(badTag), `expected parseReleaseTag rejection for "${badTag}"`)
  }

  const dev = resolveVersion({
    ref: "refs/heads/main",
    sha: "17A1F69ab6802703aecdb1e1d1f7b5c0832980ea",
    publish: false,
    now: new Date("2026-12-26T16:30:00Z"),
  })
  assert.equal(dev.tag, "")
  assert.equal(dev.versionName, "20261227.0-dev.17a1f69")
  assert.equal(dev.versionCode, 26122700)
  assert.equal(dev.isRelease, false)

  const devNoSha = resolveVersion({
    ref: "refs/heads/main",
    sha: "",
    publish: false,
    now: new Date("2026-12-26T16:30:00Z"),
  })
  assert.equal(devNoSha.versionName, "20261227.0-dev")
  assert.equal(devNoSha.versionCode, 26122700)

  assert.throws(
    () => resolveVersion({ ref: "refs/heads/main", sha: "17a1f69", publish: true }),
    /non-tag ref/,
  )
})

test("computeNextTag uses numeric sequence ordering and enforces daily limit", () => {
  const now = new Date("2026-12-26T16:30:00Z") // 2026-12-27 in UTC+8

  assert.deepEqual(computeNextTag({ tags: [], now }), {
    tag: "v20261227.1",
    versionName: "20261227.1",
    versionCode: 26122701,
  })

  assert.deepEqual(
    computeNextTag({
      tags: ["v2.0.60", "v20261226.9", "v20261227.1", "v20261227.2", "v20261227.10", "v20261227.01"],
      now,
    }),
    {
      tag: "v20261227.11",
      versionName: "20261227.11",
      versionCode: 26122711,
    },
  )

  assert.throws(
    () => computeNextTag({ tags: ["v20261227.99"], now }),
    /exceeds 99/,
  )
})

test("CLI writes all expected keys to --github-output and supports --next", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "oc-version-test-"))
  const outputPath = path.join(tmpDir, "github_output.txt")
  try {
    execFileSync(
      process.execPath,
      [
        scriptPath,
        "--ref",
        "refs/tags/v20261227.3",
        "--sha",
        "17a1f69ab6802703aecdb1e1d1f7b5c0832980ea",
        "--publish",
        "true",
        "--github-output",
        outputPath,
      ],
      { encoding: "utf8" },
    )
    const lines = fs
      .readFileSync(outputPath, "utf8")
      .trim()
      .split(/\r?\n/)
    const map = Object.fromEntries(lines.map((line) => {
      const idx = line.indexOf("=")
      return [line.slice(0, idx), line.slice(idx + 1)]
    }))
    assert.equal(map.version_name, "20261227.3")
    assert.equal(map.version_code, "26122703")
    assert.equal(map.is_release_tag, "true")
    assert.equal(map.tag, "v20261227.3")
    const expectedPin = JSON.parse(fs.readFileSync(new URL("../../nativeapp/upstream-rune-android.json", import.meta.url), "utf8"))
    const expectedTag = Number(expectedPin.commitsAhead || 0) > 0 && expectedPin.tag
      ? `${expectedPin.tag}+${expectedPin.commitsAhead}`
      : String(expectedPin.tag || expectedPin.version || "")
    assert.equal(map.upstream_tag, expectedTag)
    assert.match(map.upstream_commit_short, /^[0-9a-f]{8}$/)

    const exactPinPath = path.join(tmpDir, "pin-exact.json")
    fs.writeFileSync(
      exactPinPath,
      JSON.stringify({
        schema: 1,
        repository: "https://github.com/anomalyco/opencode",
        workspace: "packages/desktop",
        tag: "v2.6.7",
        version: "2.6.7",
        commitsAhead: 0,
        commit: "e78283a2217c8c7501c5b45a4687ab1781f8e8c2",
      }),
    )
    const exactOut = execFileSync(
      process.execPath,
      [
        scriptPath,
        "--ref",
        "refs/tags/v20261227.3",
        "--pin",
        exactPinPath,
        "--json",
      ],
      { encoding: "utf8" },
    )
    assert.equal(JSON.parse(exactOut).upstream_tag, "v2.6.7")

    const nextOut = execFileSync(
      process.execPath,
      [
        scriptPath,
        "--next",
        "--now",
        "2026-12-26T16:30:00Z",
        "--tags",
        "v20261227.1,v20261227.2,v20261227.10",
        "--json",
      ],
      { encoding: "utf8" },
    )
    assert.deepEqual(JSON.parse(nextOut), {
      tag: "v20261227.11",
      versionName: "20261227.11",
      versionCode: 26122711,
    })
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true })
  }
})
