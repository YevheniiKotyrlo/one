import { afterAll, expect, test } from 'bun:test'
import { createElement } from 'react'
import { clearDOMControl } from '../../../one-runtime/src/core/ios/dom-controls'
import { styleField } from '../../../one-runtime/src/core/style/schema'
import { EVENT_BYTES, readEvents } from '../../../one-runtime/src/core/web/event-record'
import { styleRecord } from '../../../one-runtime/src/web/client'
import { CommitOp } from '../../../one-runtime/src/web/commit'
import {
  COMMIT_WORDS,
  EventType,
  StyleUnit,
  type PeachEvent,
  type PeachNode,
} from '../../../one-runtime/src/web/coreContract'
import { createRoot } from '../../../one-runtime/src/web/react-client'

type Style = Parameters<typeof styleRecord>[0]

const runtime = process.env.ONE_REACT_RUNTIME
process.env.ONE_REACT_RUNTIME = 'one'
afterAll(() => {
  process.env.ONE_REACT_RUNTIME = runtime
})

const SURFACE = 1
const TEAL = 0xff008080
const CRIMSON = 0xffdc143c

const channel = (color: number, shift: number) => ((color >>> shift) & 255) / 255
const tinted = (color: number): Style => [
  {
    field: styleField('tintColor'),
    unit: StyleUnit.number,
    value: [channel(color, 16), channel(color, 8), channel(color, 0), 1],
  },
]
const spaced = (points: number): Style => [
  { field: styleField('lineHeight'), unit: StyleUnit.number, value: [points, 0, 0, 0] },
]
const drawnByThePage: Style = [
  { field: styleField('appearance'), unit: StyleUnit.number, value: [1, 0, 0, 0] },
]

// a core that styles every node alike and keeps what each control is configured with
function createCore() {
  const configured: { node: number; tint?: number }[] = []
  const cleared: { node: number; stays?: boolean }[] = []
  let nodes = 0
  const configure = (node: number, { tint }: { tint?: number }) =>
    void configured.push({ node, tint })
  return {
    configured,
    cleared,
    style: tinted(TEAL),
    extension: (name: string) => Number(name === 'css-cascade-v1'),
    begin: () => ({ commit() {}, abandon() {} }),
    applyCommit(
      _surface: number,
      words: Uint32Array,
      _payload: Uint8Array,
      results: number,
    ) {
      const reply = new Uint32Array(results)
      for (let at = 0; at < words.length; at += COMMIT_WORDS)
        if (words[at] === CommitOp.create) reply[3 + 2 * reply[0]++] = ++nodes
      return reply
    },
    computedStyle(_node: number) {
      return styleRecord(this.style)
    },
    configureInput: configure,
    configureProgress: configure,
    clearDOMControl: (node: number, stays?: boolean) => void cleared.push({ node, stays }),
  }
}

function openForm() {
  const core = createCore()
  const root = createRoot(
    core as unknown as Parameters<typeof createRoot>[0],
    SURFACE as never,
  )
  root.render(
    createElement(
      'form',
      null,
      createElement('input', { type: 'checkbox', defaultChecked: true }),
      createElement('input', { type: 'range', defaultValue: 40 }),
      createElement('progress', { max: 100, value: 60 }),
    ),
  )
  const controls = core.configured.map(({ node }) => node)
  expect(core.configured).toEqual(controls.map((node) => ({ node, tint: TEAL })))
  expect(controls.length).toBe(3)
  core.configured.length = 0
  const restyled = (...nodes: number[]) =>
    root.dispatch(
      nodes.map((node) => ({
        type: EventType.controlStyle,
        surface: SURFACE,
        node,
        timeMs: 0,
      })) as unknown as PeachEvent[],
    )
  return { core, controls, restyled }
}

test('a control whose tint changed is configured with the new one, and no other is', () => {
  const { core, controls, restyled } = openForm()
  const [checkbox, range, progress] = controls as [number, number, number]
  core.style = tinted(CRIMSON)
  restyled(checkbox, progress)
  expect(core.configured).toEqual([
    { node: checkbox, tint: CRIMSON },
    { node: progress, tint: CRIMSON },
  ])
  core.configured.length = 0
  restyled(checkbox, range)
  expect(core.configured).toEqual([{ node: range, tint: CRIMSON }])
})

test('a textarea whose line height changed is configured with the new one', () => {
  const core = createCore()
  const configured: { node: number; lineHeight?: number }[] = []
  core.style = spaced(20)
  const root = createRoot(
    {
      ...core,
      configureInput: (node: number, { lineHeight }: { lineHeight?: number }) =>
        void configured.push({ node, lineHeight }),
      computedStyle: () => styleRecord(core.style),
    } as unknown as Parameters<typeof createRoot>[0],
    SURFACE as never,
  )
  root.render(createElement('textarea', { defaultValue: 'A note' }))
  const node = configured[0]?.node
  expect(configured).toEqual([{ node, lineHeight: 20 }])
  core.style = spaced(30)
  root.dispatch([
    { type: EventType.controlStyle, surface: SURFACE, node, timeMs: 0 },
  ] as unknown as PeachEvent[])
  expect(configured).toEqual([
    { node, lineHeight: 20 },
    { node, lineHeight: 30 },
  ])
})

test("a control the page draws from now on leaves the platform's behind", () => {
  const { core, controls, restyled } = openForm()
  const [checkbox] = controls as [number]
  core.style = drawnByThePage
  restyled(checkbox)
  expect(core.cleared).toEqual([{ node: checkbox, stays: true }])
  expect(core.configured).toEqual([])
  core.style = tinted(CRIMSON)
  restyled(checkbox)
  expect(core.configured).toEqual([{ node: checkbox, tint: CRIMSON }])
})

test('iOS takes a control off the page where its node stays', () => {
  const calls: unknown[][] = []
  const { __peachCall } = globalThis
  Object.assign(globalThis, { __peachCall: (...call: unknown[]) => void calls.push(call) })
  try {
    clearDOMControl(1 as PeachNode)
    expect(calls).toEqual([])
    clearDOMControl(1 as PeachNode, true)
    expect(calls).toEqual([['dropControl', 1]])
  } finally {
    Object.assign(globalThis, { __peachCall })
  }
})

test('the event reaches the runtime from a record too', () => {
  const record = new DataView(new ArrayBuffer(EVENT_BYTES))
  record.setUint32(0, EventType.controlStyle, true)
  record.setUint32(4, SURFACE, true)
  record.setUint32(8, 7, true)
  const events: PeachEvent[] = []
  readEvents(record, 0, 1, events)
  expect(events.map(({ type, node }) => ({ type, node: Number(node) }))).toEqual([
    { type: EventType.controlStyle, node: 7 },
  ])
})
