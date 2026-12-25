import { expect, test } from 'bun:test'
import { configureAndroidInput } from '../../../one-runtime/src/core/android/dom-input'
import { configureInput } from '../../../one-runtime/src/core/ios/dom-controls'
import { GeneratedPseudo } from '../../../one-runtime/src/core/web/pcssContract'
import { swiftUISchemaLayouts } from '../../../one-runtime/src/globals/swift-ui-fields'
import { style, styleRecord } from '../../../one-runtime/src/web/client'
import type { SliderThumb } from '../../../one-runtime/src/web/coreContract'
import { commitDOMInput } from '../../../one-runtime/src/web/dom-input'
import type { PeachInstance } from '../../../one-runtime/src/web/react-client'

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
    if (name === 'container' && args[2] instanceof Uint8Array)
      sent.push(fieldsOf(args[2]))
  },
})

const PURPLE = 0xff663399
const thumb: SliderThumb = [48, 32, 24, 16, 2, PURPLE, 0xffffffff]

for (const [platform, configure] of Object.entries({
  Android: configureAndroidInput,
  iOS: configureInput,
}))
  test(`${platform}'s slider leaves its track and its thumb to the page, each on its own`, () => {
    let shown: { appearance: string; thumb: SliderThumb | null }
    const range = {
      node: 1,
      container: {
        core: {
          computedStyle: () => styleRecord([style.ordinal('appearance', shown.appearance)]),
          sliderThumb: () => shown.thumb,
          configureInput: configure,
        },
        surface: 1,
      },
      dom: { tag: 'input', props: { type: 'range', value: '40' } },
    } as unknown as PeachInstance
    const ignore = () => {}
    const commit = (next: typeof shown) => {
      shown = next
      sent = []
      commitDOMInput(range, ignore, ignore, ignore, ignore, () => false)
      return sent
    }

    const platforms = { appearance: 'auto', thumb: null }
    const [slider] = commit(platforms)
    expect(slider).toContain(40)
    expect(commit(platforms)).toEqual([])

    const [trackless] = commit({ appearance: 'none', thumb: null })
    expect(
      trackless!.flatMap((field, index) =>
        Object.is(field, slider![index]) ? [] : [[slider![index], field]],
      ),
    ).toEqual([[0, 1]])

    const [drawn] = commit({ appearance: 'none', thumb })
    expect(drawn!.join()).toContain(thumb.join())
    expect(commit({ appearance: 'none', thumb })).toEqual([])
    expect(commit(platforms)).toEqual([slider!])
  })

test("the thumb has the number the core's cascade knows it by", async () => {
  const names = (
    await Bun.file(
      new URL(
        '../../../peach-engine/native/core/style/cascade/rule_set.h',
        import.meta.url,
      ),
    ).text()
  )
    .match(/enum class GeneratedPseudo[^{]*{([^}]*)}/)![1]!
    .split(',')
    .map((name) => name.trim())
  expect(names.indexOf('SliderThumb')).toBe(GeneratedPseudo.SliderThumb)
})
