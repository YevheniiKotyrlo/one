import { expect, test } from 'bun:test'
import { configureAndroidInput } from '../../source/packages/one-runtime/src/core/android/dom-input'
import { configureInput } from '../../source/packages/one-runtime/src/core/ios/dom-controls'
import { swiftUISchemaLayouts } from '../../source/packages/one-runtime/src/globals/swift-ui-fields'
import { style, styleRecord } from '../../source/packages/one-runtime/src/web/client'
import { commitDOMInput } from '../../source/packages/one-runtime/src/web/dom-input'
import type { PeachInstance } from '../../source/packages/one-runtime/src/web/react-client'

const layouts = swiftUISchemaLayouts({ components: [] })
let sent: number[][] = []

// the fields of a container record, which follow its kind and their count
function fieldsOf(record: Uint8Array) {
  const view = new DataView(record.buffer, record.byteOffset, record.byteLength)
  return Array.from({ length: view.getUint32(4, true) }, (_field, index) =>
    view.getFloat64(8 + index * 8, true),
  )
}

Object.assign(globalThis, {
  __peachCall(name: string, ...args: unknown[]) {
    if (name === 'swiftUIControl') return layouts[String(args[0])]
    if (name === 'container' && args[2] instanceof Uint8Array) sent.push(fieldsOf(args[2]))
  },
})

const platforms = { Android: configureAndroidInput, iOS: configureInput }

for (const [platform, configure] of Object.entries(platforms))
  test(`${platform} hides the slider of a range the page draws`, () => {
    let appearance = 'auto'
    const range = {
      node: 1,
      container: {
        core: {
          computedStyle: () => styleRecord([style.ordinal('appearance', appearance)]),
          configureInput: configure,
        },
        surface: 1,
      },
      dom: { tag: 'input', props: { type: 'range', value: '40' } },
    } as unknown as PeachInstance
    const ignore = () => {}
    const commit = (next: string) => {
      appearance = next
      sent = []
      commitDOMInput(range, ignore, ignore, ignore, ignore, () => false)
      return sent
    }

    const [shown] = commit('auto')
    expect(shown).toContain(40)
    const [hidden] = commit('none')
    const changed = shown!.flatMap((field, index) =>
      Object.is(field, hidden![index]) ? [] : [[field, hidden![index]]],
    )
    expect(changed).toEqual([[0, 1]])
    expect(commit('none')).toEqual([])
    expect(commit('auto')).toEqual([shown!])
  })
