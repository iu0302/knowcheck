'use strict';
const reviewExamples = {
  '对照示例 · 售后规定.txt':'普通会员签收商品后 7 天内可申请退货，商品须保留原包装。',
  '对照示例 · 客服手册.txt':'普通会员收到货物后有 7 天时间办理退货，需保留商品原包装。',
  '对照示例 · 帮助中心.txt':'普通会员签收商品后 15 天内可申请退货，商品须保留原包装。',
  '对照示例 · 会员权益.txt':'高级会员签收商品后 15 天内可申请退货，商品须保留原包装。'
};
const labels = {
  exact:'相同正文', duplicate:'疑似重复', conflict:'疑似冲突', difference:'关键差异',
  scope:'核对适用范围', related:'语义相关', uncertain:'待核对'
};
function switchMode(next) {
  comparing=next;
  $('qaMode').setAttribute('aria-pressed',String(!next));
  $('reviewMode').setAttribute('aria-pressed',String(next));
  $('query').hidden=next;
  $('reviewForm').hidden=!next;
  $('comparisons').hidden=!next;
  $('result').hidden=next;
  $('guide').hidden=next || $('result').childElementCount>0;
  message();
}
function excerpt(parent,passage) {
  const block=el(parent,'blockquote');
  el(block,'small',passage.name+' · '+passage.location);
  const text=el(block,'span');
  const tokens=/\d+(?:[.,]\d+)?\s*(?:个?工作日|自然日|天|日|周|年|月|小时|分钟|元|次|%|％)?|(?:普通|高级|白金|黄金|银卡|金卡|非|付费|免费|VIP|企业|个人)(?:会员|用户|客户)|新用户|老用户|试用期|正式员工|不(?:支持|能|可|允许|得|予|接受|提供|需要)|禁止|严禁|无需/gi;
  let offset=0;
  for(const m of passage.text.matchAll(tokens)){
    text.append(passage.text.slice(offset,m.index));
    el(text,'mark',m[0]);
    offset=m.index+m[0].length;
  }
  text.append(passage.text.slice(offset));
}
function note(parent,data,origin){
  const row=el(parent,'div',null,'row');
  el(row,'b',labels[data.kind],'badge '+data.kind);
  el(row,'small',origin);
  el(parent,'p',data.reason,'reason');
  el(parent,'div','建议　'+data.advice,'advice');
}
function pairCard(area,pair) {
  const card=el(area,'article',null,'panel pair');
  const row=el(card,'div',null,'row');
  el(row,'b',labels[pair.initial.kind],'badge '+pair.initial.kind);
  el(row,'small','初筛 · 余弦相似度 '+pair.similarity.toFixed(3));
  const copies=el(card,'div',null,'copies');
  excerpt(copies,pair.left);
  excerpt(copies,pair.right);
  el(card,'p',pair.initial.reason,'reason');
  el(card,'div','建议　'+pair.initial.advice,'advice');
  if (['exact','scope','conflict'].includes(pair.initial.kind)) {
    el(card,'small','规则提示 · 请人工确认版本与适用范围');
    return;
  }
  const assessment=el(card,'div',null,'assessment');
  const btn=el(assessment,'button',chatReady?'AI 复核':'问答模型未就绪');
  btn.dataset.assess='';
  btn.onclick=()=>task(async()=>{
    btn.textContent='正在复核…';
    try {
      const request={
        leftId:pair.left.id, leftLocation:pair.left.location,
        rightId:pair.right.id, rightLocation:pair.right.location
      };
      const result=await api('/assess',{method:'POST',body:JSON.stringify(request)});
      pair.assessment=result;
      assessment.replaceChildren();
      note(assessment,result,'本地 AI 辅助复核 · 需人工确认');
    } catch(e) {
      btn.textContent='重试 AI 复核';
      message(e.message,true);
    }
  });
}
function exportReview(report) {
  const url=URL.createObjectURL(new Blob([JSON.stringify(report,null,2)],{type:'application/json'}));
  const a=document.createElement('a');
  a.href=url;
  a.download='KnowCheck-review.json';
  a.click();
  setTimeout(()=>URL.revokeObjectURL(url),30000);
}
function compare(report) {
  const area=$('comparisons');
  area.replaceChildren();
  const row=el(area,'div',null,'row compareSummary');
  el(row,'h3','检查 '+report.scanned+' 个片段 · 展示 '+report.pairs.length+' / '+report.found+' 组候选');
  if (report.pairs.length) el(row,'button','导出 JSON').onclick=()=>exportReview(report);
  el(area,'p','每个片段检索其他文档中最接近的 4 条，保留相似度 ≥ 0.70 的前 12 组。标亮处为核对线索。导出文件含原文。','small');
  if (!report.pairs.length) el(area,'div','未找到达到门槛的片段，不能据此排除所有冲突。','panel');
  for (const pair of report.pairs) pairCard(area,pair);
}
$('qaMode').onclick=()=>switchMode(false);
$('reviewMode').onclick=()=>switchMode(true);
$('source').onchange=()=>{message();$('comparisons').replaceChildren()};
$('reviewSeed').onclick=()=>upload(Object.entries(reviewExamples).map(([name,text])=>new File([text],name,{type:'text/plain'})));
$('compare').onclick=()=>task(async()=>{
  $('comparisons').replaceChildren();
  message('正在对照已有向量…');
  const report=await api('/documents/'+encodeURIComponent($('source').value)+'/review');
  message();
  compare(report);
});
if (location.hash==='#review') switchMode(true);
task(load);
