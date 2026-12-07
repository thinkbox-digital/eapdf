import test from 'node:test';
import assert from 'node:assert/strict';
import {alphabeticalFolders, chronological, collectionMessageHeaders, displaySentDate, sentTime} from '../dist/chromium/message-order.js';

test('sent time orders offsets and local dates, with stable ties and unknown dates at the end', () => {
  const rows = [
    {name: 'later', sent: "D:20261130233000-06'00'"},
    {name: 'undated'},
    {name: 'same offset time', sent: '2026-12-01T04:15:00-01:00'},
    {name: 'day only', sent: '2026-12-01'},
    {name: 'bad day', sent: '2026-02-30T04:15:00Z'},
    {name: 'same local time', sent: '2026-12-01T05:15:00'},
  ];
  assert.deepEqual(chronological(rows, row => row.sent).map(row => row.name),
    ['day only', 'same offset time', 'same local time', 'later', 'undated', 'bad day']);
  assert.equal(displaySentDate(rows[0].sent), '2026-11-30');
  assert.equal(sentTime(rows[4].sent), Infinity);
  assert.equal(rows[0].name, 'later');
});

test('folder names use case-insensitive alphabetical order with stable numeric ordering', () => {
  const folders = ['Zulu', 'alpha', 'Folder 10', 'folder 2'].map(value => ({name: {value}}));
  assert.deepEqual(alphabeticalFolders(folders).map(folder => folder.name.value),
    ['alpha', 'folder 2', 'Folder 10', 'Zulu']);
});

test('collection headers associate a local sent date by a unique message ID', () => {
  const locator = {path: 'object:8:0'};
  const member = {fileId: 'member'};
  const message = {internetMessageId: {value: '<local@example.test>'}, metadataRecordId: 'mail'};
  const inspection = {
    identification: {declaredProfile: {value: 'ci'}},
    messages: [message], files: [{id: 'member', locator}], collection: {value: {entries: [member]}},
  };
  const assets = {files: [{locator, collectionText: {From: 'Sender', 'Message-ID': '<local@example.test>'}}]};
  const details = new Map([['mail', {Sent: '2026-12-01T05:15:00'}]]);
  assert.deepEqual(collectionMessageHeaders(inspection, details, assets).get('member'),
    {From: 'Sender', Sent: '2026-12-01T05:15:00'});
  inspection.messages.push({...message, metadataRecordId: 'different'});
  assert.deepEqual(collectionMessageHeaders(inspection, details, assets).get('member'), {From: 'Sender', Sent: ''});
});
