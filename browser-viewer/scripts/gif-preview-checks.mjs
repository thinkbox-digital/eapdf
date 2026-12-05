import assert from 'node:assert/strict';
import { onePixelGif } from '../tests/attachments/gif-samples.mjs';

export async function checkGifPreviews(evaluate) {
  const fixtures = [
    { name: 'small.gif', bytes: [...onePixelGif()], width: 1, height: 1 },
    { name: 'small-frame.gif', bytes: [...onePixelGif({ width: 3, height: 2, left: 1, top: 1 })], width: 3, height: 2 },
  ];
  const oversizedScreen = [...onePixelGif({ width: 4096, height: 4096 })];
  const result = await evaluate(async ({ fixtures, oversizedScreen }) => {
    const { AttachmentViewer } = await import('./attachment-viewer.js');
    const { PortfolioThumbnails } = await import('./portfolio-thumbnails.js');
    const viewer = new AttachmentViewer();
    const dialog = [...document.querySelectorAll('#attachment-viewer')].at(-1);
    const canvas = dialog.querySelector('canvas');
    const status = dialog.querySelector('#attachment-status');
    const root = document.createElement('div');
    root.style.cssText = 'position:fixed;top:0;left:0;width:160px;height:110px;overflow:auto;';
    document.body.append(root);
    const previews = [];
    const decode = globalThis.createImageBitmap;

    try {
      for (const { name, bytes } of fixtures) {
        const data = new Uint8Array(bytes);
        const start = performance.now();
        await viewer.open(data, name, 'image/gif');
        const attachment = { width: canvas.width, height: canvas.height, visible: !canvas.hidden, ms: performance.now() - start };
        viewer.close();

        const host = document.createElement('div');
        host.style.minHeight = '1px';
        root.replaceChildren(host);
        const thumbnailStart = performance.now();
        let bitmap;
        globalThis.createImageBitmap = async (...args) => {
          const image = await decode(...args);
          bitmap = { width: image.width, height: image.height };
          return image;
        };
        const thumbnails = new PortfolioThumbnails(root, async () => data);
        let observer;
        let timer;
        try {
          await new Promise((resolve, reject) => {
            observer = new MutationObserver(() => { if (host.querySelector('img')) resolve(); });
            observer.observe(host, { childList: true });
            timer = setTimeout(() => reject(new Error(`No thumbnail for ${name}`)), 5000);
            thumbnails.observe({ id: name, name, kind: 'file', file: { streams: [{ decodedSize: { value: data.length } }] } }, host);
          });
          previews.push({ name, attachment, thumbnail: { ...bitmap, ms: performance.now() - thumbnailStart } });
        } finally {
          observer?.disconnect();
          clearTimeout(timer);
          thumbnails.close();
          globalThis.createImageBitmap = decode;
        }
      }
      let decodeCalls = 0;
      globalThis.createImageBitmap = async () => { decodeCalls++; throw new Error('Unexpected image decode'); };
      const start = performance.now();
      await viewer.open(new Uint8Array(oversizedScreen), 'oversized-screen.gif', 'image/gif');
      return { previews, guard: { decodeCalls, status: status.textContent, ms: performance.now() - start } };
    } finally {
      globalThis.createImageBitmap = decode;
      viewer.close();
      dialog.remove();
      root.remove();
    }
  }, { fixtures, oversizedScreen });

  for (const [i, preview] of result.previews.entries()) {
    const { width, height } = fixtures[i];
    assert.equal(preview.attachment.visible, true, preview.name);
    assert.deepEqual([preview.attachment.width, preview.attachment.height], [width, height]);
    assert.deepEqual([preview.thumbnail.width, preview.thumbnail.height], [width, height]);
  }
  assert.equal(result.guard.decodeCalls, 0);
  assert.match(result.guard.status, /exceeds the 16-million-pixel viewing limit/);
  return result;
}
