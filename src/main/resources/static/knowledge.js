'use strict';
const $ = id => document.getElementById(id);
let busy = false, ready = false, hasDocs = false, comparing = false, chatReady = false;
const examples = {
  '示例 · 退货与退款.txt':'签收商品后的 7 天内，可在订单详情页申请退货。退货商品必须保留原包装。\n\n退款审核通过后，货款将在 3 个工作日内原路退回到付款账户。',
  '示例 · 电子发票.txt':'需要电子发票时请前往个人中心的开票管理，选择订单并填写发票抬头，提交后系统会将电子发票发送到预留邮箱。',
  '示例 · 配送时效.txt':'工作日 16 点之前付款的订单当天出库，16 点以后付款的订单在下一个工作日发货。'
};
function el(parent, tag, text, cls) {
  const n = document.createElement(tag);
  if (text != null) n.textContent = text;
  if (cls) n.className = cls;
  parent.append(n);
  return n;
}
function message(text='', error=false) {
  $('progress').hidden = !text;
  $('progress').classList.toggle('error',error);
  $('progress').textContent = text;
}
function controls() {
  document.querySelectorAll('button,textarea,input').forEach(b => b.disabled=busy);
  $('add').disabled = $('seed').disabled = busy || !ready;
  $('ask').disabled = busy || !ready || !hasDocs;
  $('ask').textContent = $('generate').checked ? '提问 →' : '检索 →';
  $('source').disabled = busy || $('source').options.length<2;
  $('compare').disabled = $('source').disabled;
  $('reviewSeed').disabled = busy || !ready;
  document.querySelectorAll('[data-assess]').forEach(btn=>btn.disabled=busy || !chatReady);
}
async function api(path='',options={}) {
  const headers = {'X-KnowCheck':'1'};
  if (typeof options.body==='string') headers['Content-Type']='application/json';
  const response = await fetch('/api/library'+path,{...options,headers,cache:'no-store'});
  const data = await response.json();
  if (!response.ok) throw Error(data.message || '请求未完成，请稍后重试。');
  return data;
}
async function task(action) {
  if (busy) return;
  busy=true;
  controls();
  message();
  try {await action()}
  catch(e) {message(e.message || '请检查本地服务。',true)}
  finally {busy=false;controls()}
}
function clearResult() {
  $('result').replaceChildren();
  $('guide').hidden = comparing;
  $('comparisons').replaceChildren();
}
async function load() {
  ready=false;
  const {models:m,library:l} = await api();
  const mismatch = Boolean(l.digest && m.digest && m.digest!==l.digest);
  ready=Boolean(m.digest) && !mismatch;
  chatReady=m.chatReady;
  hasDocs=l.documents.length>0;
  $('state').textContent = !m.connected?'Ollama 未连接':mismatch?'索引模型不一致':!ready?'缺少向量模型':m.chatReady?'模型已就绪':'仅检索可用';
  $('setup').open = !ready || !m.chatReady;
  $('commands').textContent = 'ollama pull '+m.embedding+'\nollama pull '+m.chat;
  $('compat').textContent = mismatch?'当前库使用 '+l.model+'，请恢复原模型版本或切换知识库目录。':'向量模型用于入库和检索。问答模型只在生成回答时使用。';
  $('total').textContent = l.documents.length+' 份';
  $('parts').textContent = l.documents.reduce((sum,d)=>sum+d.parts,0)+' 个片段 · '+m.embedding;
  $('empty').hidden = hasDocs;
  $('demoBox').hidden = l.documents.length>=2;
  const selected = $('source').value;
  $('source').replaceChildren();
  for (const doc of l.documents) el($('source'),'option',doc.name).value=doc.id;
  if (l.documents.some(doc=>doc.id===selected)) $('source').value=selected;
  $('source').parentElement.hidden = l.documents.length<2;
  $('documents').replaceChildren();
  for (const doc of l.documents) {
    const row = el($('documents'),'div',null,'row doc');
    const title = el(row,'div');
    el(title,'b',doc.name);
    el(title,'small',doc.parts+' 个片段');
    const remove=el(row,'button','移除','link');
    remove.onclick = () => {
      if (!confirm('从知识库移除「'+doc.name+'」的所有片段？原文件将保留。')) return;
      task(async()=>{
        await api('/documents/'+doc.id,{method:'DELETE'});
        clearResult();
        await load();
        message('已从索引移除。');
      });
    };
  }
}
function upload(files) {
  if (!files.length || !ready) return;
  task(async()=>{
    clearResult();
    const errors=[];
    let done=0;
    for (const f of files) {
      message('正在生成向量 '+(++done)+' / '+files.length+'　'+f.name);
      try {
        if (f.size>8388608) throw Error('超过 8 MB');
        const body=new FormData();
        body.append('file',f);
        await api('/documents',{method:'POST',body});
      } catch(e) {errors.push(f.name+' · '+e.message)}
    }
    await load();
    message(['已入库 '+(files.length-errors.length)+' 份文档。',...errors].join('\n'),errors.length>0);
  });
}
function show(result,question) {
  $('guide').hidden=true;
  const area=$('result');
  area.replaceChildren();
  if (result.notice) message(result.notice,true);
  else message();
  if (result.answer) {
    const box=el(area,'section',null,'panel answer');
    el(box,'h3','AI 回答　·　参考片段 '+result.source);
    el(box,'div',result.answer);
    const reference=result.hits[result.source-1];
    const quote=el(box,'blockquote');
    el(quote,'small','引用原文　'+reference.name+' · '+reference.location);
    el(quote,'span',reference.text);
    el(box,'small','由本地模型生成，数字和适用条件请以原文为准。');
  }
  if (result.hits.length) {
    const box=el(area,'section',null,'panel');
    el(box,'h3','检索原文　·　'+result.hits.length+' 条');
    el(box,'small','问题　'+question);
    result.hits.forEach((hit,i)=>{
      const item=el(box,'article',null,'hit');
      const line=el(item,'div',null,'row');
      el(line,'b',(i+1)+'　'+hit.name);
      if (i+1===result.source) el(line,'span','回答引用','badge');
      el(item,'small',hit.location+'　·　余弦相似度 '+hit.similarity.toFixed(3));
      el(item,'p',hit.text);
    });
  }
}
$('refresh').onclick=()=>task(async()=>{clearResult();await load()});
$('add').onclick=()=>$('upload').click();
$('upload').onchange=e=>{upload(Array.from(e.target.files));e.target.value=''};
$('seed').onclick=()=>upload(Object.entries(examples).map(([name,text])=>new File([text],name,{type:'text/plain'})));
$('generate').onchange=controls;
$('query').onsubmit=e=>{
  e.preventDefault();
  const question=$('question').value.trim();
  if (!question || $('ask').disabled) return;
  const generate=$('generate').checked;
  task(async()=>{
    clearResult();
    message(generate?'正在检索并生成回答…':'正在检索…');
    const data=await api('/query',{method:'POST',body:JSON.stringify({question,generate})});
    show(data,question);
  });
};
$('question').onkeydown=e=>{if(e.ctrlKey && e.key==='Enter') $('query').requestSubmit()};
for (const button of $('guide').querySelectorAll('button')) {
  button.onclick=()=>{$('question').value=button.textContent;$('question').focus()};
}
