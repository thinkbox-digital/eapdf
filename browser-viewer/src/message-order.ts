import type {CollectionFolder, InspectionResult} from './domain/inspection.js';
import type {DocumentAssets} from './pdfjs-assets.js';

export const collectionTextKeys = ['From', 'Sent', 'Message-ID'] as const;
const folderNames = new Intl.Collator(undefined, {numeric: true, sensitivity: 'base'});
const pdfDatePattern = /^(?:D:)?(\d{4})(\d{2})?(\d{2})?(\d{2})?(\d{2})?(\d{2})?(Z|[+-])?(\d{2})?'?(\d{2})?'?$/;
const isoSentPattern = /^(\d{4})-(\d{2})-(\d{2})(?:T((?:[01]\d|2[0-3]):[0-5]\d(?::[0-5]\d(?:\.\d+)?)?)(Z|[+-]\d{2}:\d{2})?)?$/;

export function pdfDate(value: unknown): number | null {
  if (typeof value !== 'string') return null;
  const match = pdfDatePattern.exec(value);
  if (!match) return null;
  const [, year, m, d, h, min, sec, zone, zh, zm] = match;
  const month = Number(m ?? 1), day = Number(d ?? 1);
  const hour = Number(h ?? 0), minute = Number(min ?? 0), second = Number(sec ?? 0);
  const zoneHours = Number(zh ?? 0), zoneMinutes = Number(zm ?? 0);
  if (month < 1 || month > 12 || day < 1 || day > 31 || hour > 23 || minute > 59 || second > 59 ||
      zoneHours > 23 || zoneMinutes > 59 || (zone === 'Z' && zh !== undefined)) return null;
  const date = new Date(0);
  date.setUTCFullYear(Number(year), month - 1, day);
  date.setUTCHours(hour, minute, second, 0);
  if (date.getUTCMonth() !== month - 1 || date.getUTCDate() !== day) return null;
  const offset = (zoneHours * 60 + zoneMinutes) * 60_000;
  return date.getTime() + (zone === '+' ? -offset : zone === '-' ? offset : 0);
}

export function sentTime(value?: string): number {
  const text = value?.trim();
  if (!text) return Infinity;
  if (text.startsWith('D:')) return pdfDate(text) ?? Infinity;
  const match = isoSentPattern.exec(text);
  if (!match || pdfDate(match[1]! + match[2]! + match[3]!) === null) return Infinity;
  // A timezone-free timestamp has a recorded local time. Compare it consistently across viewers.
  const parsed = Date.parse(match[4] && !match[5] ? text + 'Z' : text);
  return Number.isFinite(parsed) ? parsed : Infinity;
}

export function displaySentDate(value?: string): string {
  const text = value?.trim() ?? '';
  if (text.startsWith('D:') && pdfDate(text) !== null) {
    return pdfDatePattern.exec(text)!.slice(1, 4).filter(Boolean).join('-');
  }
  return text.match(/^\d{4}-\d{2}-\d{2}/)?.[0] ?? text;
}

export function chronological<T>(items: readonly T[], sent: (item: T) => string | undefined): T[] {
  return items.map(item => ({item, time: sentTime(sent(item))}))
    .sort((a, b) => a.time - b.time)
    .map(row => row.item);
}

export function alphabeticalFolders(folders: readonly CollectionFolder[]): CollectionFolder[] {
  return [...folders].sort((a, b) => folderNames.compare(a.name.value ?? '', b.name.value ?? ''));
}

export function collectionMessageHeaders(
  inspection: InspectionResult,
  details: ReadonlyMap<string, Record<string, string>>,
  assets: DocumentAssets,
): Map<string, Record<string, string>> {
  const headers = new Map<string, Record<string, string>>();
  if (!['c', 'ci'].includes(inspection.identification.declaredProfile.value ?? '')) return headers;
  const filesByPath = new Map(inspection.files.map(file => [file.locator.path, file.id]));
  const members = new Set(inspection.collection.value?.entries.map(entry => entry.fileId));
  const catalog = new Map<string, Record<string, string> | null>();
  for (const message of inspection.messages) {
    const id = message.internetMessageId?.value;
    if (id) catalog.set(id, catalog.has(id) ? null : details.get(message.metadataRecordId) ?? null);
  }
  for (const file of assets.files) {
    const item = file.collectionText;
    const id = filesByPath.get(file.locator.path);
    if (!item || !id || !members.has(id)) continue;
    const record = catalog.get(item['Message-ID'] ?? '');
    const From = item.From || record?.From || record?.['Raw-From'] || '';
    const recorded = item.Sent || '';
    const Sent = Number.isFinite(sentTime(recorded)) ? recorded : record?.Sent || '';
    if (From || Sent) headers.set(id, {From, Sent});
  }
  return headers;
}
