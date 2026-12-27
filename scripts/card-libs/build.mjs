import {build} from 'esbuild'
import {readFileSync, writeFileSync} from 'node:fs'
import {fileURLToPath} from 'node:url'
import {createHash} from 'node:crypto'
import {deflateRawSync} from 'node:zlib'
import {strict as assert} from 'node:assert'

process.chdir(fileURLToPath(new URL('.', import.meta.url)))
const modules = 'node_modules/'
const assets = '../../app/src/main/assets/cards/'
const read = path => readFileSync(path, 'utf8').replace(/\r\n/g, '\n').trimEnd()
const pkg = name => JSON.parse(read(modules + name + '/package.json'))

// Keep notices in the actual scripts: offline HTML embeds their contents verbatim.
function notice(name, file = 'LICENSE') {
  const info = pkg(name)
  return `${name} ${info.version} (${info.license})\n${read(modules + name + '/' + file)}`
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

async function bundle(entry) {
  const result = await build({absWorkingDir:process.cwd(), entryPoints:[entry], write:false, bundle:true, minify:true,
    legalComments:'inline', format:'iife', target:'chrome100', charset:'utf8'})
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
