import { compileNativeStylesheet } from '../../source/packages/one-runtime/src/core/web/pcss-compile'

const work = process.argv[2]!
const written = await Bun.file(`${import.meta.dir}/lengths.css`).text()
await Bun.write(`${work}/lengths.sheet`, await compileNativeStylesheet(written))
