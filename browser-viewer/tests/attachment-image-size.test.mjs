import assert from 'node:assert/strict';
import {test} from 'node:test';
import { imageSize } from '../dist/chromium/attachment-viewer.js';
import { onePixelGif } from './attachments/gif-samples.mjs';

test('reads a small GIF', () => {
  assert.deepEqual(imageSize(onePixelGif()), { width: 1, height: 1, mime: 'image/gif' });
});

test('retains the logical screen when the frame is smaller', () => {
  assert.deepEqual(imageSize(onePixelGif({ width: 3, height: 2, left: 1, top: 1 })), {
    width: 3, height: 2, mime: 'image/gif',
  });
});
