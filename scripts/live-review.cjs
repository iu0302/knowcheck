// Only use an isolated test instance on port 8789 with an empty library.
const {chromium} = require('playwright-core');
const assert = require('node:assert/strict');
const fs = require('node:fs');
(async()=>{
  const browser = await chromium.launch({channel:process.env.KC_BROWSER || 'chrome',headless:true});
  try {
    const page = await browser.newPage({locale:'zh-CN',viewport:{width:1280,height:900}});
    const errors=[];
    page.on('pageerror',e=>errors.push(e.message));
    page.setDefaultTimeout(30000);
    await page.goto('http://127.0.0.1:8789/knowledge.html#review');
    await page.waitForFunction(()=>!document.querySelector('#refresh').disabled);
    assert.equal(await page.innerText('#total'),'0 份','Use an empty test library.');
    assert.equal(await page.innerText('#state'),'模型已就绪');
    await page.click('#reviewSeed');
    await page.waitForFunction(()=>!document.querySelector('#refresh').disabled,null,{timeout:120000});
    assert.equal(await page.innerText('#total'),'4 份',await page.innerText('#progress'));
    await page.click('#compare');
    await page.waitForSelector('[data-assess]');
    assert.equal(await page.locator('.pair').count(),3);
    assert.match(await page.locator('.pair').filter({hasText:'帮助中心'}).innerText(),/疑似冲突/);
    assert.match(await page.locator('.pair').filter({hasText:'会员权益'}).innerText(),/核对适用范围/);
    const reply=page.waitForResponse(r=>r.url().endsWith('/assess'),{timeout:120000});
    await page.click('[data-assess]');
    const verdict=await (await reply).json();
    console.log(verdict);
    await page.waitForSelector('.assessment .badge');
    assert.ok(verdict.reason && verdict.advice);
    const download=page.waitForEvent('download');
    await page.click('.compareSummary button');
    const path=await (await download).path();
    const data=JSON.parse(fs.readFileSync(path,'utf8'));
    assert.equal(data.pairs.length,3);
    assert.deepEqual(data.pairs.find(p=>p.assessment).assessment,verdict);
    fs.mkdirSync('target',{recursive:true});
    await page.screenshot({path:'target/review.png',fullPage:true});
    await page.setViewportSize({width:360,height:780});
    assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
    await page.click('#qaMode');
    assert(await page.isVisible('#query'));
    await page.click('#reviewMode');
    await page.selectOption('#source',{index:1});
    assert.equal(await page.locator('.pair').count(),0);
    page.on('dialog',d=>d.accept());
    for(let count=4;count>0;count--){
      assert.match(await page.locator('.doc b').first().textContent(),/^对照示例 · (售后规定|客服手册|帮助中心|会员权益)\.txt$/);
      await page.locator('.doc button').first().click();
      await page.waitForFunction(n=>document.querySelectorAll('.doc').length===n,count-1);
    }
    assert.deepEqual(errors,[]);
    console.log('Live semantic review passed');
  } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
