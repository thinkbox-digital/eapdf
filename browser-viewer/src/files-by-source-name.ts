import type { AssociatedFile } from './domain/inspection.js';

const filenames = new Intl.Collator(undefined, { numeric: true, sensitivity: 'base' });

export function filesBySourceName(
  files: readonly AssociatedFile[],
  category: (file: AssociatedFile) => number,
  label: (file: AssociatedFile) => string,
): AssociatedFile[] {
  const rows = files.map(file => ({ file, name: label(file), group: category(file) }));
  const sourceByMessage = new Map<string, string>();
  for (const { file, name } of rows) {
    if (file.afRelationship.value !== 'Source' || !/\.eml$/i.test(name)) continue;
    for (const owner of file.owners.value ?? []) {
      const previous = sourceByMessage.get(owner);
      if (previous === undefined || filenames.compare(name, previous) < 0) sourceByMessage.set(owner, name);
    }
  }

  const keyed = rows.map(row => {
    let source: string | undefined;
    if (row.file.afRelationship.value !== 'Source') {
      for (const owner of row.file.owners.value ?? []) {
        const candidate = sourceByMessage.get(owner);
        if (candidate !== undefined && (source === undefined || filenames.compare(candidate, source) < 0)) source = candidate;
      }
    }
    return { ...row, source: source ?? row.name };
  });
  keyed.sort((a, b) => a.group - b.group || filenames.compare(a.source, b.source) || filenames.compare(a.name, b.name));
  return keyed.map(row => row.file);
}
