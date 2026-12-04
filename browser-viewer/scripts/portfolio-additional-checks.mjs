import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash} from 'node:crypto';
import {readdir,readFile} from 'node:fs/promises';
import {basename,resolve} from 'node:path';

async function discoverPdfs(root) {
 return (await readdir(root)).filter(name=>/\.pdf$/i.test(name)).sort();
}

// The original private samples have dedicated feature assertions in portfolio-checks/portfolio-smoke.
export async function checkAdditionalPortfolios(browser){
 const hash=b=>createHash('sha256').update(b).digest('hex'),results=[];
 const until=async fn=>{const end=Date.now()+90000;while(Date.now()<end){if(await fn())return;await new Promise(r=>setTimeout(r,100));}throw new Error('Additional Portfolio check timed out: '+await browser.evaluate(()=>document.querySelector('#status').textContent));};
 const ready=async()=>{await browser.ready();await new Promise(r=>setTimeout(r,200));await browser.ready();};
 const openAndClassify=async(path,kind)=>{
  await ready();
  if(await browser.evaluate(()=>document.querySelector('#attachment-viewer').open))await browser.click('#attachment-close');
  await browser.open(path);
  const name=basename(path);
  await until(()=>browser.evaluate(n=>document.querySelector('#header-filename').textContent===n&&document.querySelector('#viewport').getAttribute('aria-busy')==='false',name));
  assert.equal(await browser.evaluate(()=>document.body.dataset.documentKind),kind,name);
 };

 const corpus=resolve('tests/portfolio');
 const {samples,existing}=JSON.parse(await readFile(resolve(corpus,'manifest.json'),'utf8'));
 const names=await discoverPdfs(corpus);
 assert.ok(names.length,'Required Portfolio corpus is empty');
 assert.deepEqual(names,Object.keys(samples).sort(),'Discovered PDFs must match the Portfolio manifest');
 const fixtures=[...names.map(name=>[name,samples[name]]),...Object.entries(existing)];
 for(const [file,expected] of fixtures){
  assert.ok(['pdf','portfolio','eapdf'].includes(expected.kind),file+' has a recorded classification');
  const path=resolve(corpus,file);
  const bytes=await readFile(path);
  const sha256=hash(bytes);
  if(expected.source){
   assert.equal(bytes.length,expected.source.bytes,file+' byte count');
   assert.equal(sha256,expected.source.sha256,file+' SHA-256');
  }
  await openAndClassify(path,expected.kind);
  if(expected.kind!=='portfolio'){
   const portfolioControlsHidden=await browser.evaluate(()=>
    [...document.querySelectorAll('#portfolio-toggle,#portfolio-show,#portfolio-panel')]
     .every(element=>element.hidden));
   assert.ok(portfolioControlsHidden,file+' hides Portfolio controls');
  }
  if(expected.kind==='eapdf'){
   assert.ok(await browser.evaluate(()=>!document.querySelector('#message-filter').hidden),file+' uses email navigation');
  }
  if(expected.view){
   assert.equal(await browser.evaluate(()=>document.body.dataset.portfolio),expected.view,file+' view');
  }
  if(expected.initial){
   const selectedInitial=await browser.evaluate(name=>
    document.querySelector('#breadcrumbs').textContent.includes(name)||
    (document.querySelector('#attachment-viewer').open&&document.querySelector('#attachment-title').textContent===name),
   expected.initial);
   assert.ok(selectedInitial,file+' initial document');
  }
  if(expected.rows){
   const rows=await browser.evaluate(()=>[...document.querySelectorAll('[data-portfolio-row]')].map(row=>row.textContent));
   assert.deepEqual(rows,expected.rows,file+' sorted member rows');
  }
  results.push({name:basename(path),sha256,kind:expected.kind,status:'PASS'});
  console.log(`PASS required Portfolio corpus: ${basename(path)} (${expected.kind})`);
 }

 const root=resolve('../in/portfolio'),original=new Set(['Portfolio.pdf','Portfolio2.pdf','CheatSheetCollection.pdf']);
 let privateNames;
 try{privateNames=await discoverPdfs(root);}catch{console.log('SKIP: optional private Portfolio directory unavailable.');return results;}
 for(const name of privateNames.filter(name=>!original.has(name))){
  console.log('Additional Portfolio:',name);const path=resolve(root,name),before=hash(await readFile(path));
  const expected=JSON.parse(execFileSync(process.env.M1_PYTHON??'python3',['-B','scripts/portfolio-sample-inventory.py',path],{encoding:'utf8'}));
  await openAndClassify(path,'portfolio');
  assert.equal(await browser.evaluate(()=>document.body.dataset.portfolio),expected.view);
  if(expected.split)assert.equal(await browser.evaluate(()=>document.body.dataset.portfolioSplit),expected.split);
  if(expected.position!==null&&expected.split!=='V')assert.equal(await browser.evaluate(()=>document.querySelector('#workspace').style.getPropertyValue('--portfolio-size')),expected.position+'%');
  if(expected.initial){const initial=expected.members.find(m=>m.key===expected.initial);if(initial)assert.ok((await browser.evaluate(()=>document.querySelector('#breadcrumbs').textContent)).includes(initial.name));}
  await browser.evaluate(()=>{const s=document.querySelector('select[aria-label="Portfolio layout"]');s.value='Tree';s.dispatchEvent(new Event('change'));});
  const rows=await browser.evaluate(()=>[...document.querySelectorAll('[data-portfolio-row]')].map(n=>n.textContent));
  assert.deepEqual(rows.sort(),[...expected.members.map(m=>m.name),...expected.folders.filter(f=>f.parent!==null).map(f=>f.name)].sort(),name+' complete file/folder inventory');
  const filter=async query=>{await ready();await browser.evaluate(q=>{const input=document.querySelector('input[aria-label="Filter portfolio files and metadata"]');input.value=q;input.dispatchEvent(new Event('input'));},query);await new Promise(r=>setTimeout(r,250));};
  const checks=['independent full member/folder inventory','stored initial view and split'];
  const zip=expected.members.find(m=>/\.zip$/i.test(m.name));if(zip){await filter(zip.name);assert.equal(await browser.evaluate(()=>document.querySelectorAll('[data-portfolio-row]').length),1);const bytes=await browser.download('.portfolio-card-actions button[aria-label="Download"]');assert.equal(hash(bytes),zip.sha256);checks.push('native ZIP download matches embedded bytes');}
  const pdfs=expected.members.filter(m=>/\.pdf$/i.test(m.name));
  const selected=new Map();for(const file of pdfs){const profile=/_(1s|1si|1m|1mi|1c|1ci)\.pdf$/i.exec(file.name)?.[1]??'ordinary';if(!selected.has(profile))selected.set(profile,file);}
  for(const [profile,file] of selected){
   await filter(file.name);await browser.evaluate(n=>[...document.querySelectorAll('[data-portfolio-row]')].find(b=>b.textContent===n).click(),file.name);await ready();
   await until(async()=>await browser.evaluate(()=>!!document.querySelector('.pdf-page[data-rendered="true"]')&&document.querySelector('#viewport').getAttribute('aria-busy')==='false'));
   assert.ok((await browser.evaluate(()=>document.querySelector('#breadcrumbs').textContent)).includes(file.name));assert.notEqual(await browser.evaluate(()=>document.body.dataset.portfolioSplit),'N');
   if(profile!=='ordinary'){
    await browser.click('#portfolio-toggle');await ready();assert.equal(await browser.evaluate(()=>document.body.dataset.documentKind),'eapdf');assert.equal(await browser.evaluate(()=>document.querySelector('#breadcrumbs button:last-child').textContent),file.name,'mode switch preserves newly selected member');assert.equal(await browser.evaluate(()=>document.querySelector('#export-csv').hidden),false);
    await browser.click('#portfolio-toggle');await ready();
    assert.equal(await browser.evaluate(n=>[...document.querySelectorAll('[data-portfolio-row]')].some(row=>row.textContent===n),file.name),true,'return to the actual Portfolio, including collection-profile members');
   }
   checks.push('open '+profile+' PDF member');
  }
  assert.equal(hash(await readFile(path)),before);results.push({name,sha256:before,members:expected.members.length,folders:expected.folders.length,checks,status:'PASS'});
 }
 return results;
}
