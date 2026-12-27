#!/usr/bin/env node
import { execFileSync } from "node:child_process"
import fs from "node:fs"
import path from "node:path"
import { fileURLToPath, pathToFileURL } from "node:url"

const UTC8_OFFSET_MS = 8 * 60 * 60 * 1000
const MIN_YEAR = 2020
const MAX_YEAR = 2999
const MAX_DAILY_SEQ = 99

const RELEASE_VERSION_RE = /^(\d{4})(\d{2})(\d{2})\.([1-9]\d?)$/
const DEV_VERSION_RE = /^(\d{4})(\d{2})(\d{2})\.0-dev(?:\.[0-9a-f]{4,40})?$/
const DEFAULT_PIN_PATH = fileURLToPath(
  new URL("../../nativeapp/upstream-rune-android.json", import.meta.url),
)

function pad2(value) {
  return String(value).padStart(2, "0")
}

function validateCalendarDate(year, month, day, label) {
  if (year < MIN_YEAR || year > MAX_YEAR) {
    throw new Error(`${label}: year ${year} out of supported range (${MIN_YEAR}..${MAX_YEAR})`)
  }
  const date = new Date(Date.UTC(year, month - 1, day))
  if (
    date.getUTCFullYear() !== year ||
    date.getUTCMonth() !== month - 1 ||
    date.getUTCDate() !== day
  ) {
    throw new Error(
      `${label}: invalid calendar date ${year}-${pad2(month)}-${pad2(day)}`,
    )
  }
}

function deriveVersionCode(year, month, day, seq) {
  return (year - 2000) * 1_000_000 + month * 10_000 + day * 100 + seq
}

export function formatUtc8Date(now = new Date()) {
  const date = now instanceof Date ? now : new Date(now)
  const ms = date.getTime()
  if (Number.isNaN(ms)) {
    throw new Error(`Invalid date value: ${String(now)}`)
  }
  const shifted = new Date(ms + UTC8_OFFSET_MS)
  const year = shifted.getUTCFullYear()
  const month = shifted.getUTCMonth() + 1
  const day = shifted.getUTCDate()
  return {
    year,
    month,
    day,
    yyyymmdd: `${year}${pad2(month)}${pad2(day)}`,
  }
}

export function parseVersionName(versionName) {
  if (typeof versionName !== "string" || versionName.length === 0) {
    throw new Error(`Invalid versionName: expected non-empty string, got ${String(versionName)}`)
  }

  let match = RELEASE_VERSION_RE.exec(versionName)
  let isRelease = false
  let seq = 0

  if (match) {
    isRelease = true
    seq = Number(match[4])
    if (seq < 1 || seq > MAX_DAILY_SEQ) {
      throw new Error(`Invalid versionName "${versionName}": sequence must be 1..${MAX_DAILY_SEQ}`)
    }
  } else {
    match = DEV_VERSION_RE.exec(versionName)
    if (!match) {
      throw new Error(
        `Invalid versionName "${versionName}": expected YYYYMMDD.N (N=1..99) or YYYYMMDD.0-dev[.sha]`,
      )
    }
  }

  const year = Number(match[1])
  const month = Number(match[2])
  const day = Number(match[3])
  validateCalendarDate(year, month, day, `Invalid versionName "${versionName}"`)

  return {
    versionName,
    versionCode: deriveVersionCode(year, month, day, seq),
    year,
    month,
    day,
    seq,
    isRelease,
  }
}

export function parseReleaseTag(tagName) {
  if (typeof tagName !== "string" || !tagName.startsWith("v")) {
    throw new Error(
      `Invalid release tag "${String(tagName)}": expected vYYYYMMDD.N (for example v20261227.1)`,
    )
  }
  const parsed = parseVersionName(tagName.slice(1))
  if (!parsed.isRelease) {
    throw new Error(
      `Invalid release tag "${tagName}": release tags must match vYYYYMMDD.N (N=1..99)`,
    )
  }
  return {
    tag: tagName,
    ...parsed,
  }
}

export function resolveVersion({ ref = "", sha = "", publish = false, now = new Date() } = {}) {
  if (typeof ref === "string" && ref.startsWith("refs/tags/")) {
    return parseReleaseTag(ref.slice("refs/tags/".length))
  }

  if (publish) {
    throw new Error(
      `Refusing to publish release from non-tag ref "${ref || "(empty)"}"`,
    )
  }

  const { yyyymmdd } = formatUtc8Date(now)
  const normalizedSha = typeof sha === "string" ? sha.trim().toLowerCase() : ""
  const shortSha = /^[0-9a-f]{4,40}$/.test(normalizedSha) ? normalizedSha.slice(0, 7) : ""
  const versionName = shortSha ? `${yyyymmdd}.0-dev.${shortSha}` : `${yyyymmdd}.0-dev`
  return {
    tag: "",
    ...parseVersionName(versionName),
  }
}

export function computeNextTag({ tags = [], now = new Date() } = {}) {
  const { yyyymmdd } = formatUtc8Date(now)
  const dayTagRe = new RegExp(`^v${yyyymmdd}\\.([1-9]\\d?)$`)
  let maxSeq = 0
  for (const tag of tags) {
    const match = dayTagRe.exec(String(tag).trim())
    if (!match) continue
    const seq = Number(match[1])
    if (seq > maxSeq) maxSeq = seq
  }
  const nextSeq = maxSeq + 1
  if (nextSeq > MAX_DAILY_SEQ) {
    throw new Error(
      `Daily release limit reached for ${yyyymmdd}: sequence ${nextSeq} exceeds ${MAX_DAILY_SEQ}`,
    )
  }
  const versionName = `${yyyymmdd}.${nextSeq}`
  const parsed = parseVersionName(versionName)
  return {
    tag: `v${versionName}`,
    versionName: parsed.versionName,
    versionCode: parsed.versionCode,
  }
}

export function readUpstreamSummary(pinPath = DEFAULT_PIN_PATH) {
  const pin = JSON.parse(fs.readFileSync(pinPath, "utf8"))
  const baseTag = String(pin.tag || pin.version || "")
  const commitsAhead = Number(pin.commitsAhead || 0)
  return {
    upstreamTag: commitsAhead > 0 && baseTag ? `${baseTag}+${commitsAhead}` : baseTag,
    upstreamCommitShort: String(pin.commit || "").slice(0, 8),
  }
}

function parseBoolFlag(raw, flagName) {
  if (raw === undefined || raw === "true" || raw === "1") return true
  if (raw === "false" || raw === "0" || raw === "") return false
  throw new Error(`Invalid boolean value for ${flagName}: "${raw}"`)
}

function parseArgs(argv) {
  const args = {
    ref: process.env.GITHUB_REF || "",
    sha: process.env.GITHUB_SHA || "",
    publish: false,
    now: undefined,
    githubOutput: undefined,
    next: false,
    remote: false,
    tags: undefined,
    json: false,
    pin: DEFAULT_PIN_PATH,
  }

  for (let i = 0; i < argv.length; i += 1) {
    const arg = argv[i]
    switch (arg) {
      case "--ref":
        args.ref = argv[++i] ?? ""
        break
      case "--sha":
        args.sha = argv[++i] ?? ""
        break
      case "--publish": {
        const nextVal = argv[i + 1]
        if (nextVal !== undefined && !nextVal.startsWith("--")) {
          args.publish = parseBoolFlag(argv[++i], "--publish")
        } else {
          args.publish = true
        }
        break
      }
      case "--now":
        args.now = argv[++i]
        break
      case "--github-output":
        args.githubOutput = argv[++i]
        break
      case "--next":
        args.next = true
        break
      case "--remote":
        args.remote = true
        break
      case "--tags":
        args.tags = argv[++i] ?? ""
        break
      case "--json":
        args.json = true
        break
      case "--pin":
        args.pin = argv[++i]
        break
      default:
        throw new Error(`Unknown argument: ${arg}`)
    }
  }
  return args
}

function listTagsForDay(yyyymmdd, { remote }) {
  const pattern = `v${yyyymmdd}.*`
  if (remote) {
    const out = execFileSync(
      "git",
      ["ls-remote", "--tags", "origin", `refs/tags/${pattern}`],
      { encoding: "utf8" },
    )
    const set = new Set()
    for (const line of out.split(/\r?\n/)) {
      const match = /\trefs\/tags\/(.+)$/.exec(line.trim())
      if (!match) continue
      const name = match[1].endsWith("^{}") ? match[1].slice(0, -3) : match[1]
      set.add(name)
    }
    return [...set]
  }
  const out = execFileSync("git", ["tag", "-l", pattern], { encoding: "utf8" })
  return out
    .split(/\r?\n/)
    .map((line) => line.trim())
    .filter(Boolean)
}

function formatKeyValues(record) {
  return Object.entries(record)
    .map(([key, value]) => `${key}=${value}`)
    .join("\n")
}

function main() {
  const args = parseArgs(process.argv.slice(2))
  const now = args.now ? new Date(args.now) : new Date()

  if (args.next) {
    const { yyyymmdd } = formatUtc8Date(now)
    const tags =
      args.tags !== undefined
        ? args.tags
            .split(",")
            .map((t) => t.trim())
            .filter(Boolean)
        : listTagsForDay(yyyymmdd, { remote: args.remote })
    const next = computeNextTag({ tags, now })
    const outputs = {
      tag: next.tag,
      version_name: next.versionName,
      version_code: next.versionCode,
    }
    if (args.githubOutput) {
      fs.appendFileSync(args.githubOutput, `${formatKeyValues(outputs)}\n`, "utf8")
    }
    console.log(args.json ? JSON.stringify(next) : formatKeyValues(outputs))
    return
  }

  const resolved = resolveVersion({
    ref: args.ref,
    sha: args.sha,
    publish: args.publish,
    now,
  })
  const upstream = readUpstreamSummary(args.pin)
  const outputs = {
    version_name: resolved.versionName,
    version_code: resolved.versionCode,
    is_release_tag: resolved.isRelease ? "true" : "false",
    tag: resolved.tag,
    upstream_tag: upstream.upstreamTag,
    upstream_commit_short: upstream.upstreamCommitShort,
  }
  if (args.githubOutput) {
    fs.appendFileSync(args.githubOutput, `${formatKeyValues(outputs)}\n`, "utf8")
  }
  console.log(args.json ? JSON.stringify(outputs) : formatKeyValues(outputs))
}

const isDirectExecution =
  Boolean(process.argv[1]) &&
  pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url

if (isDirectExecution) {
  main()
}
