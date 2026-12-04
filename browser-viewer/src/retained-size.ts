/** Conservative accounting for retained inspection data, not a browser heap measurement. */
export function retainedSize(value:unknown,ceiling=64*1024**2):number{
 const pending:unknown[]=[value],seen=new Set<object>();let bytes=0;
 while(pending.length&&bytes<ceiling){
  const item=pending.pop();
  if(typeof item==='string'){bytes+=item.length*2+24;continue;}
  if(!item||typeof item!=='object'){bytes+=8;continue;}
  if(seen.has(item))continue;seen.add(item);bytes+=64;
  if(ArrayBuffer.isView(item)){bytes+=item.byteLength;continue;}
  const kind = Object.prototype.toString.call(item);
  if(kind === '[object ArrayBuffer]'){bytes+=(item as ArrayBuffer).byteLength;continue;}
  if(kind === '[object Map]'){const map=item as Map<unknown,unknown>;bytes+=map.size*32;for(const [key,value] of map)pending.push(key,value);}
  else if(kind === '[object Set]'){const set=item as Set<unknown>;bytes+=set.size*16;for(const value of set)pending.push(value);}
  else for(const key in item){bytes+=key.length*2+8;pending.push((item as Record<string,unknown>)[key]);}
 }
 return Math.min(bytes,ceiling);
}
