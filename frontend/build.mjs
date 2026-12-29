import { build } from 'esbuild';
import { readFileSync, writeFileSync } from 'node:fs';

const bundle = await build({
  entryPoints: ['App.jsx'],
  bundle: true,
  minify: true,
  write: false,
  define: {'process.env.NODE_ENV': '"production"'}
});
const html = readFileSync('template.html', 'utf8');
const css = readFileSync('style.css', 'utf8');
const script = bundle.outputFiles[0].text;
writeFileSync('../index.html', html
  .replace('<body>', () => `<style>${css}</style><body>`)
  .replace('</body>', () => `<script>${script}</script></body>`));
