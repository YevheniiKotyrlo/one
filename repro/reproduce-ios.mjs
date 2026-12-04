// Shows that an iOS Release build of an app whose native.app sets location.whenInUse alone holds CLLocationManager's
// requestAlwaysAuthorization selector while its Info.plist has no NSLocationAlwaysAndWhenInUseUsageDescription, the
// purpose string App Store Connect asks such a build for (ITMS-90683).
// Needs macOS and Xcode. From the checkout: node repro/reproduce-ios.mjs [--sdk iphoneos|iphonesimulator], iphoneos
// (a build for iOS devices, as App Store Connect gets) by default.
// Exits 1 while the Release binary holds requestAlwaysAuthorization without that purpose string, 0 once either
// changes, and 2 when a step fails, the build leaves One.Location out, or the built Info.plist lacks the
// NSLocationWhenInUseUsageDescription the config sets.
import { execFile, spawn } from 'node:child_process'
import { cpSync, createWriteStream, existsSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync } from 'node:fs'
import { release, tmpdir } from 'node:os'
import { basename, join, relative, resolve, sep } from 'node:path'
import process from 'node:process'
import { fileURLToPath } from 'node:url'

const checkout = resolve(import.meta.dirname, '..')
export const alwaysSelector = 'requestAlwaysAuthorization'
export const whenInUseSelector = 'requestWhenInUseAuthorization'
export const alwaysKey = 'NSLocationAlwaysAndWhenInUseUsageDescription'
export const whenInUseKey = 'NSLocationWhenInUseUsageDescription'
const purposeStringKey = /^NS\w+UsageDescription$/
const destinations = { iphoneos: 'generic/platform=iOS', iphonesimulator: 'generic/platform=iOS Simulator' }
const minute = 60_000

class StepFailure extends Error {}

const hasPurposeString = (purposeStrings, key) =>
  typeof purposeStrings[key] === 'string' && purposeStrings[key].trim() !== ''

// The verdict on a finished build: xcodebuild's exit status, the link set prebuild wrote (undefined when it wrote
// none), the app's Mach-O files that hold each location selector, and the built Info.plist's purpose strings.
export const judge = ({ status, linkSet, selectorHolders, purposeStrings }) => {
  if (linkSet === undefined) {
    return { exitCode: 2, verdict: 'one prebuild wrote no ios/one-link-set.json, so the Release build compiles every group' }
  }
  if (status !== 0) return { exitCode: 2, verdict: `xcodebuild exited ${status}` }
  const groups = linkSet.groups.length ? linkSet.groups.join(', ') : 'none'
  if (selectorHolders[whenInUseSelector].length === 0) {
    return {
      exitCode: 2,
      verdict: `the Release binary holds no ${whenInUseSelector} selector, so the build left One.Location out (groups: ${groups})`,
    }
  }
  if (!hasPurposeString(purposeStrings, whenInUseKey)) {
    return { exitCode: 2, verdict: `the Release Info.plist has no ${whenInUseKey}, though native.app.location.whenInUse sets it` }
  }
  const holders = selectorHolders[alwaysSelector]
  if (holders.length && !hasPurposeString(purposeStrings, alwaysKey)) {
    return {
      exitCode: 1,
      verdict:
        `${holders.join(', ')} holds the ${alwaysSelector} selector, and the Release Info.plist has ${whenInUseKey} ` +
        `but no ${alwaysKey} (groups: ${groups})`,
    }
  }
  if (holders.length) {
    return {
      exitCode: 0,
      verdict: `${holders.join(', ')} holds the ${alwaysSelector} selector, and the Release Info.plist has ${alwaysKey} (groups: ${groups})`,
    }
  }
  return { exitCode: 0, verdict: `the Release binary holds no ${alwaysSelector} selector (groups: ${groups})` }
}

let workspace
const redact = (text) => {
  let redacted = String(text).replaceAll(process.execPath, 'node')
  for (const [path, name] of [
    [workspace, '<workspace>'],
    [checkout, '<checkout>'],
  ]) {
    if (path) redacted = redacted.replaceAll(path, name)
  }
  return redacted.replaceAll(/\/Users\/[^/\s]+\//g, '~/')
}

const read = (command, args, { cwd } = {}) =>
  new Promise((resolveRead, rejectRead) => {
    execFile(
      command,
      args,
      { cwd, encoding: 'utf8', maxBuffer: 256 * 1024 * 1024, timeout: 2 * minute, killSignal: 'SIGKILL', windowsHide: true },
      (error, stdout) => {
        if (error) rejectRead(new StepFailure(`${redact([command, ...args].join(' '))} failed: ${redact(error.message)}`))
        else resolveRead(stdout.trim())
      }
    )
  })

const killProcessGroup = (pid) => {
  try {
    process.kill(-pid, 'SIGKILL')
  } catch (error) {
    if (error.code !== 'ESRCH') throw error
  }
}

let logs
let stepCount = 0
const step = (label, command, args, { minutes, ...options }) =>
  new Promise((resolveStep, rejectStep) => {
    stepCount += 1
    const logFile = join(logs, `${String(stepCount).padStart(2, '0')}-${label.replaceAll(/[^\w.-]+/g, '-')}.log`)
    const described = redact([command, ...args].join(' '))
    const log = createWriteStream(logFile)
    const child = spawn(command, args, { stdio: ['ignore', 'pipe', 'pipe'], detached: true, windowsHide: true, ...options })
    child.stdout.pipe(log, { end: false })
    child.stderr.pipe(log, { end: false })
    let timedOut = false
    const deadline = setTimeout(() => {
      timedOut = true
      killProcessGroup(child.pid)
    }, minutes * minute)
    child.on('error', (error) => {
      clearTimeout(deadline)
      rejectStep(new StepFailure(`${described} did not start: ${error.message}`))
    })
    child.on('close', (code, signal) => {
      clearTimeout(deadline)
      log.end(() => {
        const lines = readFileSync(logFile, 'utf8').split('\n')
        if (timedOut) {
          rejectStep(new StepFailure(`${label} (${described}) did not exit within ${minutes} minutes; its process group was killed`))
          return
        }
        const status = code ?? signal
        console.log(`${label}: ${described} exited ${status}`)
        resolveStep({ status, lines })
      })
    })
  })

const requiredStep = async (label, command, args, options) => {
  const result = await step(label, command, args, options)
  if (result.status !== 0) {
    for (const line of result.lines.filter((text) => text.trim()).slice(-30)) console.log(`  ${redact(line)}`)
    throw new StepFailure(`${label} exited ${result.status}`)
  }
  return result
}

const plistJson = async (file) => JSON.parse(await read('plutil', ['-convert', 'json', '-o', '-', file]))

const purposeStringsOf = (plist) =>
  Object.fromEntries(Object.entries(plist).filter(([key]) => purposeStringKey.test(key)))

const describePurposeStrings = (purposeStrings) =>
  Object.entries(purposeStrings)
    .map(([key, value]) => `${key} (${JSON.stringify(value)})`)
    .join(', ') || 'none'

const selectorLines = async (file, selector) =>
  (await read('otool', ['-v', '-s', '__TEXT', '__objc_methname', file]))
    .split('\n')
    .map((line) => line.trim())
    .filter((line) => new RegExp(`^[0-9a-f]+\\s+${selector}$`).test(line))

const filesBelow = (folder, test) => {
  if (!existsSync(folder)) return []
  return readdirSync(folder, { withFileTypes: true, recursive: true })
    .filter((entry) => entry.isFile() && test(entry.name))
    .map((entry) => join(entry.parentPath, entry.name))
}

const machOFiles = (appBundle, executable) => {
  const files = [join(appBundle, executable)]
  const frameworks = join(appBundle, 'Frameworks')
  if (existsSync(frameworks)) {
    for (const name of readdirSync(frameworks).filter((entry) => entry.endsWith('.framework'))) {
      files.push(join(frameworks, name, name.slice(0, -'.framework'.length)))
    }
  }
  return files.filter((file) => existsSync(file))
}

const reproduce = async () => {
  if (process.platform !== 'darwin') throw new StepFailure(`needs macOS with Xcode; this is ${process.platform}`)
  const sdkOption = process.argv.indexOf('--sdk')
  const sdk = sdkOption === -1 ? 'iphoneos' : process.argv[sdkOption + 1]
  if (!Object.hasOwn(destinations, sdk)) throw new StepFailure(`--sdk takes ${Object.keys(destinations).join(' or ')}, not ${sdk}`)
  const xcode = (await read('xcodebuild', ['-version'])).split('\n').join(' ')
  const sdkVersion = await read('xcrun', ['--sdk', sdk, '--show-sdk-version'])
  const revision = await read('git', ['rev-parse', '--short=9', 'HEAD'], { cwd: checkout })
  const bunVersion = await read('bun', ['--version'])
  console.log(
    `macOS ${await read('sw_vers', ['-productVersion'])} (${process.arch}, Darwin ${release()}), node ${process.versions.node}, ` +
      `bun ${bunVersion}, one checkout at ${revision}; ${xcode}, ${sdk} SDK ${sdkVersion}`
  )

  workspace = mkdtempSync(join(tmpdir(), 'one-repro-'))
  logs = process.env.REPRO_LOGS ? resolve(process.env.REPRO_LOGS) : join(workspace, 'logs')
  mkdirSync(logs, { recursive: true })
  await requiredStep('install the workspace', 'bun', ['install'], { cwd: checkout, minutes: 20 })
  await requiredStep('build one and its workspace dependencies', 'bun', ['x', 'turbo', 'run', 'build', '--filter=one...'], {
    cwd: checkout,
    minutes: 60,
  })
  const app = join(workspace, 'app')
  const source = join(checkout, 'repro')
  const generated = new Set(['node_modules', 'tmp', 'android', 'ios', 'dist', '.yarn', 'yarn.lock'])
  cpSync(source, app, { recursive: true, filter: (path) => !generated.has(relative(source, path).split(sep)[0]) })
  await requiredStep('pack the workspace packages repro/ asks for', process.execPath, [join(source, 'use-workspace-packages.mjs'), app], {
    cwd: checkout,
    minutes: 15,
  })
  await requiredStep('install repro/', 'bun', ['install'], { cwd: app, minutes: 20 })
  const environment = { ...process.env, NO_COLOR: '1', FORCE_COLOR: '0' }
  const prebuild = await requiredStep(
    'one prebuild',
    process.execPath,
    [join(app, 'node_modules', 'one', 'run.mjs'), 'prebuild', '--platform', 'ios'],
    { cwd: app, env: environment, minutes: 45 }
  )
  for (const line of prebuild.lines.filter((text) => text.startsWith('[One] '))) console.log(`  ${redact(line)}`)

  const linkSetFile = join(app, 'ios', 'one-link-set.json')
  const linkSet = existsSync(linkSetFile) ? JSON.parse(readFileSync(linkSetFile, 'utf8')) : undefined
  console.log(`ios/one-link-set.json: ${linkSet === undefined ? 'not written' : JSON.stringify(linkSet)}`)
  const noSelectors = { [alwaysSelector]: [], [whenInUseSelector]: [] }
  if (linkSet === undefined) return judge({ status: 0, linkSet, selectorHolders: noSelectors, purposeStrings: {} })

  const xcworkspace = readdirSync(join(app, 'ios')).find((name) => name.endsWith('.xcworkspace'))
  if (!xcworkspace) throw new StepFailure('one prebuild wrote no ios/*.xcworkspace')
  const scheme = xcworkspace.slice(0, -'.xcworkspace'.length)
  const generatedPlist = join(app, 'ios', scheme, 'Info.plist')
  if (!existsSync(generatedPlist)) throw new StepFailure(`one prebuild wrote no ios/${scheme}/Info.plist`)
  console.log(`ios/${scheme}/Info.plist purpose strings: ${describePurposeStrings(purposeStringsOf(await plistJson(generatedPlist)))}`)

  const derivedData = join(workspace, 'build')
  const buildArguments = [
    '-workspace', join('ios', xcworkspace), '-scheme', scheme, '-configuration', 'Release', '-sdk', sdk,
    '-destination', destinations[sdk], '-derivedDataPath', derivedData, 'CODE_SIGNING_ALLOWED=NO', 'build',
  ]
  const build = await step('xcodebuild', 'xcodebuild', buildArguments, { cwd: app, env: environment, minutes: 90 })
  for (const line of build.lines.filter((text) => /^\*\* BUILD (SUCCEEDED|FAILED) \*\*$/.test(text))) console.log(`  ${line}`)
  if (build.status !== 0) {
    const errors = [...new Set(build.lines.filter((text) => /: error: /.test(text)))]
    for (const line of errors.slice(0, 10)) console.log(`  ${redact(line)}`)
    return judge({ status: build.status, linkSet, selectorHolders: noSelectors, purposeStrings: {} })
  }

  const oneObjects = filesBelow(
    join(derivedData, 'Build', 'Intermediates.noindex', 'Pods.build', `Release-${sdk}`, 'One.build'),
    (name) => name.endsWith('.o')
  ).sort()
  const objectsWithAlways = []
  for (const object of oneObjects) {
    if ((await selectorLines(object, alwaysSelector)).length) objectsWithAlways.push(basename(object))
  }
  console.log(
    `One's Release object files: ${oneObjects.length}; those holding the ${alwaysSelector} selector: ${objectsWithAlways.join(', ') || 'none'}`
  )

  const products = join(derivedData, 'Build', 'Products', `Release-${sdk}`)
  const appName = readdirSync(products).find((name) => name.endsWith('.app'))
  if (!appName) throw new StepFailure(`the build left no .app in ${redact(products)}`)
  const appBundle = join(products, appName)
  const info = await plistJson(join(appBundle, 'Info.plist'))
  const selectorHolders = { [alwaysSelector]: [], [whenInUseSelector]: [] }
  for (const file of machOFiles(appBundle, info.CFBundleExecutable)) {
    const name = relative(products, file)
    for (const selector of [alwaysSelector, whenInUseSelector]) {
      const lines = await selectorLines(file, selector)
      if (lines.length) selectorHolders[selector].push(name)
      if (lines.length || name === join(appName, info.CFBundleExecutable)) {
        console.log(`otool -v -s __TEXT __objc_methname ${name}: ${lines.join('; ') || `no ${selector}`}`)
      }
    }
  }
  const purposeStrings = purposeStringsOf(info)
  console.log(`${appName}/Info.plist purpose strings: ${describePurposeStrings(purposeStrings)}`)
  return judge({ status: build.status, linkSet, selectorHolders, purposeStrings })
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  for (const event of ['uncaughtException', 'unhandledRejection']) {
    process.on(event, (error) => {
      console.log(`verdict: a step threw: ${redact(error?.stack ?? error)}`)
      process.exit(2)
    })
  }
  let outcome
  try {
    outcome = await reproduce()
  } catch (error) {
    if (!(error instanceof StepFailure)) throw error
    outcome = { exitCode: 2, verdict: `a step failed: ${redact(error.message)}` }
  } finally {
    if (workspace) rmSync(workspace, { recursive: true, force: true })
  }
  console.log(`verdict: ${outcome.verdict}`)
  process.exitCode = outcome.exitCode
}
