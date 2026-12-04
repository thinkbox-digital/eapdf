/** Shorten known generator descriptions without changing stored provenance or other descriptions. */
export function sourceFileDescription(description:string,isSource:boolean):string {
  const legacyAttachment='Attached PST email reconstructed as RFC 822 with headers, body, and nested attachments';
  if(!isSource&&(description===legacyAttachment||description.startsWith(legacyAttachment+';')))
    return 'Attached email exported from PST'+description.slice(legacyAttachment.length);
  if(!isSource)return description;
  if(description.startsWith('Exported RFC 822 conversion source. MBOX preprocessing:'))return 'Email source extracted from MBOX';
  if(description.startsWith('Exported RFC 822 conversion source. PST preprocessing:'))return 'Email source exported from PST';
  if(description==='Original RFC 822 source'||description==='Original international email source')return 'Original EML source';
  return description;
}
