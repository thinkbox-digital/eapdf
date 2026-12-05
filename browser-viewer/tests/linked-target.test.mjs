import assert from 'node:assert/strict';
import {test} from 'node:test';
import {classifyLinkedTarget} from '../dist/chromium/linked-target.js';

const hosts = [
  [true, [
    'localhost', 'LOCALHOST.', 'example.localhost', 'evil.com.localhost.', 'example.local',
    'example.local.', 'printer', 'printer.', 'printer:443',
    '0.0.0.0', '0.255.255.255',
    '10.0.0.0', '10.255.255.255',
    '127.0.0.0', '127.255.255.255', '127.1', '0x7f.0.0.1', '0177.0.0.1', '2130706433',
    '169.254.0.0', '169.254.255.255',
    '172.16.0.0', '172.31.255.255',
    '192.168.0.0', '192.168.255.255',
    '[::]', '[::1]', '[0:0:0:0:0:0:0:1]:443',
    '[fc00::]', '[fdff:ffff:ffff:ffff:ffff:ffff:ffff:ffff]',
    '[fe80::]', '[febf:ffff:ffff:ffff:ffff:ffff:ffff:ffff]',
    '[::ffff:0.0.0.0]', '[::ffff:10.0.0.1]', '[::ffff:127.0.0.1]',
    '[::ffff:169.254.0.1]', '[::ffff:ac1f:ffff]', '[::ffff:192.168.0.1]',
  ]],
  [false, [
    'example.com', 'example.com.', 'localhost.example.com', 'example.local.com', 'evil-localhost.com',
    '1.0.0.0', '8.8.8.8', '9.255.255.255', '11.0.0.0',
    '126.255.255.255', '128.0.0.0',
    '169.253.255.255', '169.255.0.0',
    '172.15.255.255', '172.32.0.0',
    '192.167.255.255', '192.169.0.0',
    '[::2]', '[2001:4860:4860::8888]', '[fbff::]', '[fe00::]', '[fe7f::]', '[fec0::]',
    '[::ffff:8.8.8.8]', '[::ffff:172.32.0.0]',
  ]],
];

for (const [localNetwork, names] of hosts) {
  for (const host of names) {
    for (const protocol of ['http', 'https']) {
      test(`${protocol}://${host}`, () => {
        assert.deepEqual(classifyLinkedTarget(new URL(`${protocol}://${host}/document.pdf`)), {
          insecureHttp: protocol === 'http',
          localNetwork,
        });
      });
    }
  }
}
