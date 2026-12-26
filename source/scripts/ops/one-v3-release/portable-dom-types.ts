import { readFileSync, realpathSync } from 'node:fs'
import { join, resolve } from 'node:path'
import {
  ModuleKind,
  ModuleResolutionKind,
  SymbolFlags,
  TypeFlags,
  type API,
  type Checker,
  type Type,
} from 'typescript/async'
import { createCompilerAPI } from '../../lib/native-typescript'

// portableDom.d.ts and universal.d.ts are written by hand. this holds the names of their
// members to those of lib.dom.d.ts that the runtime's own classes answer. it compares no
// member's type, and nothing the runtime answers without a class, such as window.
const repo = realpathSync(resolve(import.meta.dir, '../../..'))
const runtime = join(repo, 'packages/one-runtime/src/')
const framework = join(repo, 'packages/one-v3/')
const environment = framework + 'env/universal.d.ts'
const portableDom = framework + 'src/dom/portableDom.d.ts'
const client = runtime + 'web/react-client.ts'

// each class by its file, with the web's name of what it answers for
const classes: Readonly<Record<string, Readonly<Record<string, string>>>> = {
  'core/web/dom-animations.ts': { ElementAnimation: 'Animation' },
  'core/web/dom-inline-style.ts': { DOMInlineStyle: 'CSSStyleDeclaration' },
  'core/web/dom-intersection.ts': {
    IntersectionObserver: 'IntersectionObserver',
    IntersectionObserverEntry: 'IntersectionObserverEntry',
  },
  'core/web/dom-list.ts': { DOMList: 'NodeListOf' },
  'core/web/dom-media.ts': {
    MediaQueryList: 'MediaQueryList',
    MediaQueryListEvent: 'MediaQueryListEvent',
  },
  'core/web/dom-mutations.ts': {
    MutationObserver: 'MutationObserver',
    MutationRecord: 'MutationRecord',
  },
  'core/web/dom-observers.ts': {
    ResizeObserver: 'ResizeObserver',
    ResizeObserverEntry: 'ResizeObserverEntry',
  },
  'core/web/dom-selection.ts': { PeachRange: 'Range', PeachSelection: 'Selection' },
  'core/web/dom-storage.ts': { Storage: 'Storage' },
  'core/web/dom-tables.ts': { TableCollection: 'HTMLCollectionOf' },
  'core/web/dom-token-list.ts': { DOMTokenList: 'DOMTokenList' },
  'web/dom-clipboard.ts': { ClipboardItem: 'ClipboardItem' },
  'web/dom-events.ts': Object.fromEntries(
    [
      ...['Event', 'ErrorEvent', 'PromiseRejectionEvent', 'CustomEvent', 'UIEvent'],
      ...['MouseEvent', 'PointerEvent', 'WheelEvent', 'Touch', 'TouchEvent'],
      ...['InputEvent', 'ClipboardEvent', 'FocusEvent', 'CompositionEvent'],
      ...['KeyboardEvent', 'SubmitEvent', 'ToggleEvent', 'AnimationEvent'],
      ...['TouchList', 'TransitionEvent'],
    ].map((name) => [name, name]),
  ),
  'web/dom-file.ts': { FileList: 'FileList' },
  'web/dom-matrix.ts': { DOMMatrixReadOnly: 'DOMMatrixReadOnly' },
  'web/dom-rect.ts': { DOMRect: 'DOMRect', DOMRectReadOnly: 'DOMRectReadOnly' },
  'web/dom-view-transition.ts': { PeachViewTransition: 'ViewTransition' },
  'web/dom-window.ts': { DOMDocument: 'Document' },
}

// the portable name of a type the web calls otherwise
const portableNames: Readonly<Record<string, string>> = {
  CSSStyleDeclaration: 'InlineStyle',
  HTMLCollectionOf: 'Collection',
  NodeListOf: 'NodeList',
  TouchList: 'TouchList',
}

const leftOut: Readonly<Record<string, readonly string[]>> = {
  // one class answers for every tag, and for these it reads the member of another tag
  HTMLButtonElement: ['value'],
  HTMLDataElement: ['value'],
  HTMLDataListElement: ['options'],
  HTMLFormElement: ['autocomplete', 'rel', 'target'],
  HTMLHRElement: ['width'],
  HTMLIFrameElement: ['height', 'width'],
  HTMLImageElement: ['height', 'name', 'width'],
  HTMLInputElement: ['height', 'width'],
  HTMLLIElement: ['value'],
  HTMLOutputElement: ['defaultValue', 'value'],
  HTMLPreElement: ['width'],
  HTMLSelectElement: ['showPicker'],
  HTMLSourceElement: ['height', 'width'],
  HTMLStyleElement: ['disabled'],
  HTMLTableCellElement: ['height', 'width'],
  HTMLTableColElement: ['width'],
  HTMLTableElement: ['width'],
  HTMLVideoElement: ['currentSrc', 'height', 'width'],
  // the runtime's own host, and an attribute HTML has retired
  HTMLAnchorElement: ['host', 'name'],
  // its WebGPU context has no portable type
  HTMLCanvasElement: ['getContext'],
  // always null and always empty
  InputEvent: ['dataTransfer', 'getTargetRanges'],
  // React's has no iterator
  TouchList: ['[Symbol.iterator]'],
}
const deprecated: ReadonlySet<string> = new Set([
  ...['addListener', 'cancelBubble', 'removeListener', 'returnValue', 'srcElement'],
])

// the types of what stands in for an element, each with the class that answers for it
const partial = {
  PageElement: ['core/web/dom-attributes.ts', 'ElementAttributes'],
  OffsetParent: ['core/web/dom-geometry.ts', 'ElementGeometry'],
} as const
// the page's root was typed as a whole element before, and an app that reads one of these
// off it still has to check
const unansweredByPage = [
  ...['addEventListener', 'blur', 'children', 'click', 'closest', 'contains'],
  ...['dispatchEvent', 'focus', 'getAnimations', 'hasPointerCapture', 'matches'],
  ...['nodeName', 'nodeType', 'ownerDocument', 'parentElement', 'parentNode'],
  ...['querySelector', 'querySelectorAll', 'releasePointerCapture'],
  ...['removeEventListener', 'setPointerCapture', 'textContent'],
]

// an app hands the one on where the other is asked for
const passes = [
  ['Element', 'HTMLElement'],
  ['Element', 'SVGElement'],
  ['HTMLTextAreaElement', 'HTMLInputElement'],
] as const
// an HTMLElement passes for the element of any other tag
const strict: ReadonlySet<string> = new Set([
  ...['HTMLCanvasElement', 'HTMLDialogElement', 'HTMLFormElement', 'HTMLImageElement'],
  ...['HTMLInputElement', 'HTMLSelectElement', 'HTMLTextAreaElement', 'HTMLVideoElement'],
])

// a handler typed by One is also given to components typed by React, whose event of the
// same name has to have each member. isComposing is on React's native event alone.
const handled = [
  ...['AnimationEvent', 'FocusEvent', 'KeyboardEvent', 'MouseEvent', 'PointerEvent'],
  ...['TouchEvent', 'TransitionEvent', 'WheelEvent'],
]

async function globalType(checker: Checker, name: string) {
  const symbol = await checker.resolveName(name, SymbolFlags.Type)
  return symbol && checker.getDeclaredTypeOfSymbol(symbol)
}

async function exportedType(checker: Checker, file: string, ...path: readonly string[]) {
  let symbol = await checker.getSymbolOfSourceFile(file)
  for (const name of path) {
    const members = symbol && (await checker.getExportsOfModule(symbol))
    symbol = members?.find((member) => member.name === name)
  }
  return symbol && checker.getDeclaredTypeOfSymbol(symbol)
}

// a symbol's key ends in a number of the program it is of
async function members(checker: Checker, type: Type | undefined) {
  const properties = type ? await checker.getPropertiesOfType(type) : []
  return new Set(
    properties.map(({ name }) => name.replace(/^.*@(\w+)@\d+$/, '[Symbol.$1]')),
  )
}

export async function checkPortableDomTypes() {
  const api = createCompilerAPI({ cwd: repo })
  let failures: string[]
  try {
    failures = await findFailures(api)
  } finally {
    await api.close()
  }
  if (failures.length) throw new Error(failures.join('\n'))
}

async function findFailures(api: API) {
  const options = {
    allowArbitraryExtensions: true,
    allowImportingTsExtensions: true,
    customConditions: ['source'],
    module: ModuleKind.Preserve,
    moduleResolution: ModuleResolutionKind.Bundler,
    noEmit: true,
    skipLibCheck: true,
    strict: true,
    types: [],
  }
  const snapshot = await api.createSnapshot({
    createPrograms: [
      {
        rootFiles: [client, ...Object.keys(classes).map((file) => runtime + file)],
        compilerOptions: {
          ...options,
          lib: ['lib.esnext.d.ts', 'lib.dom.d.ts', 'lib.dom.iterable.d.ts'],
        },
      },
      {
        rootFiles: [environment],
        compilerOptions: { ...options, lib: ['lib.esnext.d.ts'], skipLibCheck: false },
      },
    ],
  })
  const [own, portable] = snapshot.operation.createdPrograms.map(
    ({ id }) => snapshot.getProject(id)!.checker,
  ) as [Checker, Checker]

  const failures: string[] = []
  const fail = (type: string, names: readonly string[], problem: string) => {
    if (names.length) failures.push(`${type} ${problem}: ${names.toSorted().join(', ')}`)
  }

  // fails for each member the web has, the runtime answers and the types leave out
  async function compare(name: string, answered: ReadonlySet<string>, type?: Type) {
    const onWeb = await globalType(own, name)
    if (!onWeb) throw new Error(`the web has no ${name}`)
    const declared = await members(portable, type ?? (await portableType(name)))
    const out = leftOut[name] ?? []
    const missing = [...(await members(own, onWeb))].filter(
      (member) =>
        answered.has(member) && !declared.has(member) && !deprecated.has(member),
    )
    fail(
      name,
      missing.filter((member) => !out.includes(member)),
      'answers what the portable types leave out',
    )
    fail(
      name,
      out.filter((member) => !missing.includes(member)),
      'has members in leftOut that nothing leaves out',
    )
  }

  const portableType = (name: string) =>
    portableNames[name]
      ? exportedType(portable, portableDom, 'DOM', portableNames[name])
      : globalType(portable, name)

  // the members of a class of the runtime
  async function answers(file: string, name: string) {
    const type = await exportedType(own, file, name)
    if (!type) throw new Error(`${file} exports no ${name}`)
    return members(own, type)
  }

  const { globals, htmlTags }: { globals: string[]; htmlTags: string[] } = JSON.parse(
    readFileSync(join(framework, 'src/capabilities/manifest.generated.json'), 'utf8'),
  )
  const element = await answers(client, 'PeachInstance')
  await compare('HTMLElement', element)
  // a tag is held to what it adds to every element
  const plain = await globalType(portable, 'HTMLElement')
  const shared = await members(own, await globalType(own, 'HTMLElement'))
  const added = new Set([...element].filter((member) => !shared.has(member)))
  const byTag = await globalType(own, 'HTMLElementTagNameMap')
  const portableElement = await exportedType(portable, portableDom, 'DOM', 'Element')
  if (!portableElement) throw new Error('the portable types have no Element')
  // what a handler and an inline ref are given
  const handedByTag = await exportedType(portable, portableDom, 'DOM', 'ElementByTag')
  const elements = new Set<string>()
  for (const tag of htmlTags) {
    const property = await byTag?.getProperty(tag)
    const type = property && (await own.getTypeOfSymbol(property))
    const name = (await type?.getSymbol())?.name
    if (!name) continue
    if (name !== 'HTMLElement') elements.add(name)
    const listed = await handedByTag?.getProperty(tag)
    const handed = await members(
      portable,
      listed ? await portable.getTypeOfSymbol(listed) : portableElement,
    )
    fail(
      `<${tag}>`,
      [...(await members(portable, (await portableType(name)) ?? plain))].filter(
        (member) => !handed.has(member),
      ),
      'hands its handlers an element without',
    )
  }
  for (const name of elements) {
    const type = (await portableType(name)) ?? plain
    await compare(name, added, type)
    fail(
      name,
      [...(await members(portable, type))].filter((member) => !element.has(member)),
      'declares what no member of the runtime answers',
    )
    if (
      !strict.has(name) &&
      !(plain && type && (await portable.isTypeAssignableTo(plain, type)))
    )
      failures.push(`HTMLElement does not pass for ${name}`)
  }

  for (const [file, names] of Object.entries(classes))
    for (const [name, web] of Object.entries(names))
      await compare(web, await answers(runtime + file, name))

  for (const [name, [file, root]] of Object.entries(partial)) {
    const type = await exportedType(portable, portableDom, 'DOM', name)
    if (!type) {
      failures.push(`the portable types have no ${name}`)
      continue
    }
    const answered = await answers(runtime + file, root)
    const known = name === 'PageElement' ? unansweredByPage : []
    const refused: string[] = []
    const declared: string[] = []
    for (const member of await portable.getPropertiesOfType(type)) {
      const { flags } = await portable.getTypeOfSymbol(member)
      ;(flags & TypeFlags.Never ? refused : declared).push(member.name)
    }
    fail(
      name,
      refused.filter((member) => answered.has(member)),
      'refuses what the runtime answers',
    )
    fail(
      name,
      declared.filter((member) => !answered.has(member) && !known.includes(member)),
      'declares what no member of the runtime answers',
    )
    if (!(await portable.isTypeAssignableTo(type, portableElement)))
      failures.push(`${name} does not pass for an Element`)
  }
  for (const pair of passes)
    for (const [from, to] of [pair, pair.toReversed()] as [string, string][]) {
      const [source, target] = [await portableType(from), await portableType(to)]
      if (!source || !target || !(await portable.isTypeAssignableTo(source, target)))
        failures.push(`${from} does not pass for ${to}`)
    }

  const untyped: string[] = []
  for (const name of globals)
    if (!(await portable.resolveName(name, SymbolFlags.Value))) untyped.push(name)
  fail('globalThis', untyped, 'has what the portable types leave out')
  const [, environmentProgram] = snapshot.operation.createdPrograms
  for (const { text } of await environmentProgram.getSemanticDiagnostics())
    failures.push(text)

  const react = (await environmentProgram.getSourceFileNames()).find((file) =>
    file.endsWith('/@types/react/index.d.ts'),
  )
  if (!react) throw new Error('the portable types do not reach React')
  for (const name of handled) {
    const given = await members(portable, await exportedType(portable, react, name))
    if (!given.size) throw new Error(`React has no ${name}`)
    const handed = await exportedType(portable, portableDom, 'DOM', name)
    fail(
      name,
      [...(await members(portable, handed))].filter(
        (member) => !given.has(member) && member !== 'isComposing',
      ),
      "holds what React's event lacks",
    )
  }

  return failures
}

if (import.meta.main) await checkPortableDomTypes()
