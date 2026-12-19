const {chromium} = require('playwright-core');
const fs = require('node:fs');
const {pathToFileURL}=require('node:url');
const assert = require('node:assert/strict');
const path = require('node:path');
(async()=>{
 const browser = await chromium.launch({channel:process.env.KC_BROWSER || 'chrome',headless:true});
 try{
 const page = await browser.newPage({locale:'zh-CN',viewport:{width:1240,height:888}});
 page.setDefaultTimeout(10000);
 const errors=[];
 page.on('pageerror', e => errors.push(String(e)));
 page.on('request', r => {if(!/^(file:|blob:|http:\/\/127\.0\.0\.1:8787)/.test(r.url()))errors.push(r.url())});
 const fit=async()=>assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 fs.mkdirSync('target/demo', {recursive:true});
 await page.goto('http://127.0.0.1:8787');
 const save=async file=>{
   const download=page.waitForEvent('download');
   await page.click('#save');
   await (await download).saveAs(file);
 };
 await page.screenshot({path:'target/kc-home.png'});
 await page.click('#example');
 await page.waitForSelector('#review');
 await page.screenshot({path:'target/kc-demo.png',fullPage:true});
 await save('target/demo/index.html');
 await page.click('#reset');
 const sample={name:'退款说明.txt',mimeType:'text/plain',buffer:Buffer.from('退款政策 </script><img src=x onerror=alert(1)>，')};
 await page.setInputFiles('#files',[sample,sample,{...sample,name:'bad.pdf'}]);
 await page.click('#scan');
 await page.waitForSelector('#review');
 console.log(await page.innerText('#total'),await page.innerText('#meta'));
 assert.equal(await page.locator('details').count(),4);
 await page.click('#docs');
 assert.equal(await page.locator('.file').count(),3);
 await page.click('#issues');
 await save('target/kc-untrusted.html');
 await page.context().setOffline(true);
 await page.goto(pathToFileURL(path.resolve('target/kc-untrusted.html')).href);
 assert.equal(await page.locator('img').count(),0);
 await page.fill('#search','退款');
 assert.equal(await page.locator('details').count(),3);
 await page.goto(pathToFileURL(path.resolve('target/demo/index.html')).href);
 assert.equal(await page.locator('details').count(),6);
 await page.locator('.cat').nth(1).click();
 assert.equal(await page.locator('details').count(),1);
 assert.deepEqual(await page.locator('#rows mark').allTextContents(), ['7','两','15','三']);
 await page.setViewportSize({width:360,height:780});
 await fit();
 await page.screenshot({path:'target/kc-mobile.png',fullPage:true});
 assert.deepEqual(errors,[]);
 console.log('UI PASS');
 }finally{await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1})
