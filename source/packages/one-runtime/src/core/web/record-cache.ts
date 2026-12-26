const MOST_RECORDS = 128
// a record and its key, whose letters take two bytes at most
const MOST_BYTES = 4096

// keeps the last records asked for
export function recordCache() {
  const records = new Map<string, Uint8Array>()
  let schema: number | undefined
  return (key: string, fingerprint: number, compile: () => Uint8Array) => {
    if (schema !== fingerprint) {
      records.clear()
      schema = fingerprint
    }
    let record = records.get(key)
    if (record) records.delete(key)
    else {
      record = compile()
      if (record.length + key.length * 2 > MOST_BYTES) return record
      // the compiler hands out a view of a larger buffer
      record = record.slice()
      if (records.size === MOST_RECORDS) records.delete(records.keys().next().value!)
    }
    records.set(key, record)
    return record
  }
}
