import { readFileSync } from 'node:fs'
import { expect, test } from 'bun:test'

import {
  iosHostFileLabel,
  iosHostLinkVariants,
  iosHostVariantLabel,
} from '../../source/packages/peach-engine/core-abi/build/ios-host-sources'

const host = new URL('../../source/packages/peach-engine/core-abi/ios/', import.meta.url)

test('each variant of a host file is known by its file', () => {
  for (const file of ['PeachMount', 'PeachJSC', 'PeachReactViewController']) {
    const label = `react-${file}`
    const variants = iosHostLinkVariants(
      readFileSync(new URL(`${file}.mm`, host), 'utf8'),
      ['video', 'web', 'media'],
      [],
    )
    expect(variants.length).toBeGreaterThan(1)
    const names = variants.map(({ requires }) => iosHostVariantLabel(label, requires))
    expect(new Set(names).size).toBe(variants.length)
    for (const name of names) expect(iosHostFileLabel(name)).toBe(label)
  }
})

test('an object without variants is known by its own name', () => {
  for (const label of [
    'react-PeachImage',
    'cascade-layers.cpp',
    'react-PeachSwiftUILink',
  ])
    expect(iosHostFileLabel(label)).toBe(label)
})
