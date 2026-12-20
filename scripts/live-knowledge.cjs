// Optional integration check on a dedicated, empty test library with both Ollama models.
const { chromium } = require('playwright-core');
const assert = require('node:assert/strict');
const fs = require('node:fs');
(async()=>{
  const browser = await chromium.launch({channel:process.env.KC_BROWSER || 'chrome',headless:true});
  try {
    const page = await browser.newPage({locale:'zh-CN',viewport:{width:1280,height:900}});
    page.setDefaultTimeout(120000);
    const errors=[];
    page.on('pageerror', e=>errors.push(String(e)));
    await page.goto('http://127.0.0.1:8789/knowledge.html');
    await page.waitForFunction(()=>document.querySelector('#state').textContent!=='正在连接…');
    assert.equal(await page.innerText('#state'),'模型已就绪');
    assert.equal(await page.innerText('#total'),'0 份','Use a fresh test directory.');
    await page.click('#seed');
    await page.waitForFunction(()=>!document.querySelector('#refresh').disabled);
    assert.equal(await page.innerText('#total'),'3 份',await page.innerText('#progress'));
    await page.reload();
    await page.waitForFunction(()=>!document.querySelector('#ask').disabled);
    const ask = async question => {
      await page.fill('#question',question);
      const request = page.waitForResponse(r=>r.url().endsWith('/query'));
      await page.click('#ask');
      const response = await (await request).json();
      await page.waitForFunction(()=>!document.querySelector('#ask').disabled);
      console.log(question, response.answer, response.notice, response.hits[0]?.location);
      return response;
    };
    let result = await ask('签收后最晚几天能申请退货？');
    assert.match(result.answer,/7|七/);
    assert.match(result.hits[result.source-1].text,/7 天/);
    assert.match(await page.innerText('blockquote'),/原包装/);
    fs.mkdirSync('target',{recursive:true});
    await page.screenshot({path:'target/knowledge.png',fullPage:true});
    await page.setViewportSize({width:375,height:812});
    assert(await page.evaluate(()=>document.body.scrollWidth<=innerWidth));
    await page.setViewportSize({width:1280,height:900});
    await page.uncheck('#generate');
    result=await ask('电子发票从哪里申请？');
    assert.match(result.hits[0].name,/发票/);
    assert.equal(result.answer,'');
    await page.check('#generate');
    result=await ask('电子发票从哪里申请？');
    assert.match(result.answer,/开票管理/);
    assert.match(result.hits[result.source-1].name,/发票/);
    result=await ask('包裹什么时候发出？');
    assert.match(result.answer,/当天/);
    assert.match(result.answer,/下一?个工作日/);
    result=await ask('法国的首都是哪里？');
    assert.equal(result.answer,'');
    page.on('dialog', d=>d.accept());
    for(let count=3;count>0;count--){
      assert.match(await page.locator('.doc b').first().textContent(),/^示例 · (退货与退款|配送时效|电子发票)\.txt$/);
      await page.locator('.doc button').first().click();
      await page.waitForFunction(n=>document.querySelectorAll('.doc').length===n,count-1);
    }
    assert.deepEqual(errors,[]);
    console.log('Live knowledge UI passed');
  } finally {await browser.close()}
})().catch(e=>{console.error(e);process.exitCode=1});
