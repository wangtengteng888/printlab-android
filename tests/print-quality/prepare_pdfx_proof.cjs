// Private worker for prepare_pdfx_proof.py. Only extract numbered CMYK composites.
const fs = require('node:fs');
const createGhostscript = require('@jspawn/ghostscript-wasm');

async function main() {
  const [source, destination] = process.argv.slice(2);
  if (process.argv.length !== 4 || !fs.statSync(destination).isDirectory()) {
    throw new Error('Run prepare_pdfx_proof.py to create a temporary working directory.');
  }
  const input = fs.readFileSync(source);
  if (!input.subarray(0, 1024).includes('%PDF-')) throw new Error('Expected PDF input.');

  process.argv[1] = 'gs';
  const wasm = fs.readFileSync(require.resolve('@jspawn/ghostscript-wasm/gs.wasm'));
  const gs = await createGhostscript({
    instantiateWasm(imports, complete) {
      const module = new WebAssembly.Module(wasm);
      const instance = new WebAssembly.Instance(module, imports);
      complete(instance, module);
      return instance.exports;
    },
  });
  gs.FS.writeFile('/source.pdf', input);
  const status = gs.callMain([
    '-q', '-dSAFER', '-dNOPAUSE', '-dBATCH', '-dPDFSTOPONERROR',
    '-sDEVICE=tiffsep', '-r300', '-dOverprint=/enable',
    '-dUsePDFX3Profile=true', '-dPrinted=true',
    '-sOutputFile=/page-%02d.tif', '/source.pdf',
  ]);
  if (status) throw new Error(`Ghostscript exited with ${status}`);
  for (const name of gs.FS.readdir('/')) {
    if (!/^page-[0-9]+\.tif$/.test(name)) continue;
    fs.writeFileSync(require('node:path').join(destination, name),
        gs.FS.readFile('/' + name), {flag: 'wx'});
  }
}

main().catch(error => { console.error(error.message); process.exitCode = 1; });
