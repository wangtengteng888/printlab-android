// Render the captured print stream using @jspawn/ghostscript-wasm 0.0.2.
const fs = require('node:fs');
const path = require('node:path');
const createGhostscript = require('@jspawn/ghostscript-wasm');

async function main() {
  const [source, outputDirectory] = process.argv.slice(2);
  // The WASM port serializes argv[1] as an ISO-8859-1 environment variable.
  process.argv[1] = 'gs';
  const wasm = fs.readFileSync(require.resolve('@jspawn/ghostscript-wasm/gs.wasm'));
  const ghostscript = await createGhostscript({
    instantiateWasm(imports, complete) {
      const module = new WebAssembly.Module(wasm);
      const instance = new WebAssembly.Instance(module, imports);
      complete(instance, module);
      return instance.exports;
    },
  });
  ghostscript.FS.writeFile('/input.ps', fs.readFileSync(source));
  const status = ghostscript.callMain(['-q', '-dSAFER', '-dNOPAUSE', '-dBATCH',
    '-sDEVICE=png16m', '-r300', '-sOutputFile=/page-%02d.png', '/input.ps']);
  if (status) throw new Error(`Ghostscript exited with ${status}`);
  fs.mkdirSync(outputDirectory, {recursive: true});
  for (const name of ghostscript.FS.readdir('/').filter(n => /^page-\d+\.png$/.test(n))) {
    fs.writeFileSync(path.join(outputDirectory, name), ghostscript.FS.readFile('/' + name));
  }
}

main().catch(error => { console.error(error); process.exitCode = 1; });
