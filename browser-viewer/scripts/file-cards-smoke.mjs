import {chromium} from 'playwright';
import assert from 'node:assert/strict';
import {resolve} from 'node:path';

const extension=resolve('dist/chromium');
const context=await chromium.launchPersistentContext('',{headless:true,
  executablePath:process.env.CHROMIUM_PATH??'/snap/chromium/current/usr/lib/chromium-browser/chrome',
  args:[`--load-extension=${extension}`,`--disable-extensions-except=${extension}`]});
try {
  const worker=context.serviceWorkers()[0]??await context.waitForEvent('serviceworker');
  const page=await context.newPage();
  await page.goto(`chrome-extension://${new URL(worker.url()).host}/viewer.html`);
  await page.evaluate(async()=>{
    const {FilesPanel}=await import('./files-panel.js');
    const observed=value=>({value});
    const file=(name,owner,rel)=>({id:name,filename:observed(name),unicodeFilename:observed(null),
      afRelationship:observed(rel),owners:observed([owner]),locator:{path:name},
      streams:[{locator:{path:name},decodedSize:observed(125),mimeType:observed('text/plain')}]});
    const files=[file('mail10.eml','first','Source'),file('Mail2.EML','second','Source'),
      file('A.txt','first','Data'),file('Z.txt','second','Data')];
    const messages=['first','second'].map(id=>({id,metadataRecordId:id}));
    const doc={details:new Map([['first',{Subject:'First by date',Sent:'2000-01-01'}],
      ['second',{Subject:'Second by date',Sent:'2010-01-01'}]]),inspection:{files,messages,
      diagnostics:[],identification:{declaredProfile:observed('m')},coverage:{associatedFiles:'present'}}};
    const panel=new FilesPanel({files:document.querySelector('#files'),count:document.querySelector('#file-count'),
      title:document.querySelector('#files-title'),details:document.querySelector('#selection-details')},
      {busy:()=>false,conversationsEnabled:()=>false,index:()=>[],singleMessage:()=>undefined,download:()=>{},view:()=>{}});
    panel.setDescriptions(doc,new Map([['Mail2.EML','Exported RFC 822 conversion source. MBOX preprocessing: full provenance'],['mail10.eml','Email sources']]));
    panel.show(doc);
    window.showLargeFileList=()=>{
      doc.inspection.files=[
        ...Array.from({length:3},(_,i)=>file(`mail${3-i}.eml`,'first','Source')),
        ...Array.from({length:297},(_,i)=>file(`attachment${297-i}.txt`,'first','Data'))
      ];
      panel.show(doc);
    };
  });
  const cards=page.locator('#files .file-card');
  assert.deepEqual(await cards.locator('.file-name').allTextContents(),['Mail2.EML','mail10.eml','Z.txt','A.txt']);
  const first=cards.first();
  assert.equal(await first.locator('.file-heading').innerText(),'Mail2.EML (125 B)');
  assert.deepEqual(await first.locator('.file-description').allTextContents(),['Second by date','Email source extracted from MBOX']);
  assert.deepEqual(await cards.nth(1).locator('.file-description').allTextContents(),['First by date']);
  assert.equal(await page.getByText(/^Show (more|less)$/i).count(),0);
  const genericLabels=cards.getByText(/^Email sources?$/i);
  assert.equal(await genericLabels.count(),0);
  assert.deepEqual(await page.locator('.file-category-heading > span:not(.badge)').allTextContents(),['Email sources','Email attachments']);
  await page.evaluate(()=>window.showLargeFileList());
  assert.equal(await cards.first().locator('.file-name').textContent(),'mail1.eml');
  const headings=page.locator('#files h3.file-category-heading');
  assert.deepEqual(await headings.allTextContents(),['Email sources 3','Email attachments 297']);
  assert.equal(await page.locator('#files li[aria-posinset="1"] h3').textContent(),'Email sources 3');
  assert.equal(await cards.first().getAttribute('aria-posinset'),'2');
  assert.equal(await cards.first().getAttribute('aria-setsize'),'302');
  assert.equal(await genericLabels.count(),0);
  assert.equal(await cards.locator('.file-role').count(),0);
  assert.ok(await cards.count()<80,'Large inventories mount only visible rows and overscan');
  assert.equal(await page.getByText(/^Show (more|less)$/i).count(),0);
  console.log('PASS: file cards use source filename order and show size, subject and source in grouped and virtual lists.');
} finally {await context.close();}
