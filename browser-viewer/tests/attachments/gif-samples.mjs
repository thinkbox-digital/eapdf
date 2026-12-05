// A complete one-pixel GIF with a two-color global palette.
export function onePixelGif({ width = 1, height = 1, left = 0, top = 0 } = {}) {
  const bytes = Uint8Array.from([
    71, 73, 70, 56, 57, 97,
    1, 0, 1, 0, 0x80, 0, 0,
    0, 0, 0, 255, 255, 255,
    0x2c, 0, 0, 0, 0, 1, 0, 1, 0, 0,
    2, 2, 0x4c, 0x01, 0, 0x3b,
  ]);
  const view = new DataView(bytes.buffer);
  view.setUint16(6, width, true);
  view.setUint16(8, height, true);
  view.setUint16(20, left, true);
  view.setUint16(22, top, true);
  return bytes;
}
