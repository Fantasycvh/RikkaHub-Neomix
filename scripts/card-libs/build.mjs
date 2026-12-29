import {build} from 'esbuild'
import {readFileSync, writeFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {createHash} from 'node:crypto'
import {deflateRawSync} from 'node:zlib'
import {strict as assert} from 'node:assert'
import {extractSymbols} from './extract-symbols.mjs'

process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const modules = 'node_modules/'
const assets = '../../app/src/main/assets/cards/'
const read = path => readFileSync(path, 'utf8').replace(/\r\n/g, '\n').trimEnd()
const pkg = name => JSON.parse(read(modules + name + '/package.json'))
const sha256 = path => createHash('sha256').update(readFileSync(path)).digest('hex')

// Keep notices in the actual scripts: offline HTML embeds their contents verbatim.
function notice(name, file = 'LICENSE', fallbackLicense = '') {
  const info = pkg(name)
  const licenseName = info.license || fallbackLicense
  assert(licenseName, `Missing license metadata for ${name}`)
  return `${name} ${info.version} (${licenseName})\n${read(modules + name + '/' + file)}`
}
function emit(name, js, notices = []) {
  const license = notices.join('\n\n')
  assert(!license.includes('*/'))
  const content = (license ? '/*!\n' + license + '\n*/\n' : '') + js.trimEnd() + '\n'
  assert(!/<\/script|\b(fetch|XMLHttpRequest|Worker)\s*\(/i.test(content), name)
  if (process.argv.includes('--check')) assert.equal(read(assets + name) === content.trimEnd(),true, name)
  else writeFileSync(assets + name,content)
  console.log(name,Buffer.byteLength(content),'bytes, deflate',deflateRawSync(content,{level:9}).length)
}

async function bundle(entry, plugins = []) {
  const result = await build({absWorkingDir:process.cwd(), entryPoints:[entry], write:false, bundle:true, minify:true,
    legalComments:'inline', format:'iife', target:'chrome100', charset:'utf8', plugins})
  return result.outputFiles[0].text
}

emit('rikka-geo.min.js', await bundle('geo.js'),
  [notice('@flatten-js/core'), notice('@flatten-js/interval-tree')])
const upstream = readFileSync(modules + 'smiles-drawer/dist/smiles-drawer.min.js')
assert.equal(createHash('sha256').update(upstream).digest('hex'),
  '3c756602a120b8ac1590fd7d79e84458a851aacef1243d3974c2289b88f4e45d')
const source = upstream.toString().replace(/\/\/# sourceMappingURL=.*$/m,'')
assert(source.includes('Bundled license information'))
emit('smiles-drawer.min.js',source,[
  notice('smiles-drawer','LICENSE.md'),notice('chroma-js'),read('Apache-2.0.txt')])
emit('rikka-chem.min.js',await bundle('chem.js'))

assert.equal(sha256(modules + 'schematic-symbols/dist/index.js'),
  '33ee9e660104a350c346befc06bc765641fbcbf6f9359ecd05d8e58644931d5e')
assert.equal(sha256(modules + '@microsoft/quantum-viz.js/dist/qviz.min.js'),
  'cc99aaeacfc152c0d5965b7097f06a55fffb90f0556ca98341c5a8809ae932c3')
assert.equal(sha256(modules + '@microsoft/quantum-viz.js/lib/index.js'),
  '141e315c25b5b99a66c19b5bb3edca4795f5bd3303db33b9cc4d839cc2f9cc84')

const {symbols: upstreamSymbols} = await import('./node_modules/schematic-symbols/dist/index.js')
const extractedSymbols = extractSymbols(upstreamSymbols)
const symbolsPlugin = {
  name: 'rikka-symbols',
  setup(b) {
    b.onResolve({filter: /^rikka:symbols$/}, args => ({path: args.path, namespace: 'rikka-symbols'}))
    b.onLoad({filter: /.*/, namespace: 'rikka-symbols'}, () => ({
      contents: `export default ${JSON.stringify(extractedSymbols)}`,
      loader: 'js',
    }))
  },
}
emit('rikka-diag.min.js', await bundle('diag.js', [symbolsPlugin]), [
  notice('schematic-symbols', 'LICENSE', 'MIT'),
  notice('@microsoft/quantum-viz.js', 'LICENSE.txt'),
])
emit('rikka-edu.min.js', await bundle('edu.js'))
