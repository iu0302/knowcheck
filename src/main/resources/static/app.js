'use strict';
const $ = id => document.getElementById(id);
const snapshot = JSON.parse($('snapshot').textContent);
const template = document.documentElement.cloneNode(true);
const groups = {
  exact: ['正文重复', '#117f74'],
  similar: ['高度相似', '#5781d1'],
  read: ['读取异常', '#e37c68'],
  chunk: ['分块质量', '#e3aa49']
};
let queue = [], busy = false, report, tab, category;
function node(parent, tag, text, cls) {
  const el = document.createElement(tag);
  if (text != null) el.textContent = text;
  if (cls) el.className = cls;
  parent.append(el);
  return el;
}
function message(text='') {
  $('message').textContent = text;
  $('message').hidden = !text;
}
function refresh() {
  $('names').replaceChildren();
  $('queue').hidden = !queue.length;
  $('selected').textContent = '已选 ' + queue.length + ' 份文档';
  queue.forEach((f,i) => {
    const row = node($('names'),'div',null,'row');
    node(row,'span',f.name);
    node(row,'small',Math.ceil(f.size/1024)+' KB');
    const remove = node(row,'button','移除','link');
    remove.disabled = busy;
    remove.onclick = () => {queue.splice(i,1); message(); refresh()};
  });
  $('scan').disabled = busy || !queue.length;
  $('scan').textContent = busy ? '正在体检…' : '开始体检 →';
  for (const id of ['example','clear','choose']) $(id).disabled = busy;
}
function enqueue(list) {
  if (busy) return;
  const next = [...queue,...list];
  if (next.length > 24) return message('每批最多 24 份，请分批选择。');
  if (next.some(f => !/\.(pdf|docx?|txt|md|markdown)$/i.test(f.name))) return message('请选择 PDF、Word、Markdown 或 TXT 文件。');
  if (next.some(f => f.size > 8388608) || next.reduce((n,f)=>n+f.size,0) >= 33554432) return message('单份不能超过 8 MB，整批请求不能超过 32 MB。');
  queue = next;
  message();
  refresh();
}
async function run(example) {
  if (busy) return;
  busy = true;
  message();
  refresh();
  try {
    const body = new FormData();
    if (!example) queue.forEach(f=>body.append('files',f));
    const res = example ? await fetch('/api/example') :
      await fetch('/api/check',{method:'POST',headers:{'X-KnowCheck':'1'},body});
    const data = await res.json();
    if (!res.ok) return message(data.message || '体检失败，请检查文档数量和大小。');
    show(data);
    queue = [];
  } catch {
    message('体检失败，请确认 KnowCheck 服务已启动，或尝试拆分文档后重试。');
  } finally {
    busy = false;
    refresh();
  }
}
function fileLabel(id) {
  return '#' + id + ' ' + report.files[id-1].name;
}
function show(data) {
  report = data;
  tab = 'issues';
  category = '';
  $('start').hidden = true;
  $('review').hidden = false;
  $('sample').hidden = !data.example;
  $('search').value = '';
  const total = data.files.length;
  const affected = new Set(data.issues.flatMap(i=>i.files)).size;
  const high = data.issues.filter(i=>i.level==='high').length;
  $('meta').textContent = total+' 份文档　·　'+data.files.reduce((n,f)=>n+f.blocks,0)+' 个文本块　·　'+new Date(data.created).toLocaleString('zh-CN',{hour12:false});
  $('donut').style.background = 'conic-gradient(#108779 '+(affected/total*100)+'%,#e4efec 0)';
  $('affected').textContent = affected+' / '+total;
  $('total').textContent = data.issues.length ? '发现 '+data.issues.length+' 项问题' : '未发现规则命中';
  $('levels').textContent = high+' 项优先处理 · '+(data.issues.length-high)+' 项待复核';
  $('categories').replaceChildren();
  for (const [key,[label,color]] of Object.entries(groups)) {
    const n = data.issues.filter(i=>i.category===key).length;
    const b = node($('categories'),'button',null,'cat');
    const row = node(b,'span',null,'row');
    node(row,'span',label);
    node(row,'b',n);
    const bar = node(node(b,'span',null,'track'),'span',null,'bar');
    bar.style.width = (n/Math.max(1,data.issues.length)*100)+'%';
    bar.style.background = color;
    b.onclick = () => select('issues',key);
  }
  draw();
  window.scrollTo(0,0);
}
function select(view, filter='') {
  tab = view;
  category = filter;
  $('search').value = '';
  draw();
}
// Align the two short excerpts only. Never allocate a document-sized LCS matrix.
function highlight(parent, text, other) {
  const a = Array.from(text), b = Array.from(other);
  const lengths = Array.from({length:a.length+1},()=>new Uint16Array(b.length+1));
  for (let i=a.length-1;i>=0;i--) {
    for (let j=b.length-1;j>=0;j--) {
      lengths[i][j] = a[i]===b[j] ? 1+lengths[i+1][j+1] : Math.max(lengths[i+1][j],lengths[i][j+1]);
    }
  }
  let i=0, j=0, buffer='', changed=false;
  while (i<a.length) {
    const same = a[i]===b[j];
    if (!same && j<b.length && lengths[i][j+1]>lengths[i+1][j]) {
      j++;
      continue;
    }
    if (changed===same && buffer) {
      node(parent,changed?'mark':'span',buffer);
      buffer='';
    }
    changed = !same;
    if (same) j++;
    buffer+=a[i++];
  }
  if (buffer) node(parent,changed?'mark':'span',buffer);
}
function draw() {
  const search = $('search').value.toLowerCase().trim();
  const issues = tab === 'issues';
  $('issues').classList.toggle('active',issues);
  $('docs').classList.toggle('active',!issues);
  $('options').replaceChildren();
  const options = issues ? [['','全部'], ...Object.entries(groups).map(([k,[v]])=>[k,v])] :
    [['','全部'],['affected','有问题'],['clean','未发现问题']];
  for (const [k,label] of options) {
    const b = node($('options'),'button',label,k===category?'active':'');
    b.setAttribute('aria-pressed',String(k===category));
    b.onclick = () => {category=k; draw()};
  }
  const rows = $('rows');
  rows.replaceChildren();
  if (issues) {
    for (const item of report.issues) {
      if (category && item.category!==category) continue;
      const names = item.files.map(fileLabel).join('　·　');
      if (!(item.title+' '+names).toLowerCase().includes(search)) continue;
      const el = node(rows,'details');
      el.open = rows.childElementCount===1;
      const summary = node(el,'summary');
      const high = item.level==='high';
      node(summary,'span',high?'优先处理':'待复核',high?'severity high':'severity');
      node(summary,'b',item.title);
      node(summary,'span',names,'refs');
      const info = node(el,'div',null,'info');
      node(info,'p',item.detail);
      if (item.evidence.length) {
        const evidence = node(info,'div',null,'evidence');
        item.evidence.forEach((text,i)=>{
          const q = node(evidence,'blockquote');
          if (item.category==='similar') node(q,'small',fileLabel(item.files[i]));
          if (item.category==='similar') highlight(q,text,item.evidence[1-i]);
          else node(q,'span',text);
        });
      }
      node(info,'p','建议　'+item.advice,'advice');
    }
  } else {
    for (const f of report.files) {
      const related = report.issues.filter(i=>i.files.includes(f.id));
      if (category && category !== (related.length?'affected':'clean')) continue;
      if (![fileLabel(f.id),...related.map(i=>i.title)].some(s=>s.toLowerCase().includes(search))) continue;
      const row = node(rows,'div',null,'file');
      node(row,'b',fileLabel(f.id));
      node(row,'small',f.chars+' 字符 · '+f.blocks+' 个文本块');
      node(row,'span',related.length?related.length+' 项问题':'未发现问题',related.length?'severity':'severity clean');
    }
  }
  $('count').textContent = '共 '+rows.childElementCount+(issues?' 项':' 份');
  if (!rows.childElementCount) node(rows,'div','没有符合条件的记录','empty');
}
// Export from a pristine shell. Never serialize the upload queue or unescaped document text.
async function save() {
  $('save').disabled = true;
  message();
  try {
    const root = template.cloneNode(true);
    for (const [tag,selector,path] of [['style','link','app.css'],['script','script[src]','app.js']]) {
      const asset = await fetch(path);
      if (!asset.ok) throw Error();
      const inline = document.createElement(tag);
      inline.textContent = await asset.text();
      root.querySelector(selector).replaceWith(inline);
    }
    root.querySelector('#snapshot').textContent = JSON.stringify(report).replaceAll('<','\\u003c');
    const meta = document.createElement('meta');
    meta.httpEquiv='Content-Security-Policy';
    meta.content="default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; base-uri 'none'; form-action 'none'";
    root.querySelector('head').prepend(meta);
    const url = URL.createObjectURL(new Blob(['<!doctype html>\n',root.outerHTML],{type:'text/html;charset=utf-8'}));
    const a = document.createElement('a');
    a.download = 'KnowCheck-'+report.created.slice(0,10)+'.html';
    a.href = url;
    a.click();
    setTimeout(()=>URL.revokeObjectURL(url),30000);
  } catch {message('导出失败，请检查本地服务是否仍在运行。')}
  finally {$('save').disabled = false}
}
$('issues').onclick = ()=>select('issues');
$('docs').onclick = ()=>select('docs');
$('search').oninput = draw;
if (snapshot) {
  $('status').textContent = '离线报告';
  $('reset').hidden = true;
  $('save').hidden = true;
  show(snapshot);
} else {
  $('library').hidden = false;
  $('start').hidden = false;
  $('choose').onclick = ()=>$('files').click();
  $('files').onchange = e=>{enqueue(e.target.files); e.target.value=''};
  $('clear').onclick = ()=>{queue=[];message();refresh()};
  $('drop').ondragover = e=>{e.preventDefault();$('drop').classList.add('over')};
  $('drop').ondragleave = ()=>$('drop').classList.remove('over');
  $('drop').ondrop = e=>{e.preventDefault();$('drop').classList.remove('over');enqueue(e.dataTransfer.files)};
  $('example').onclick = ()=>run(true);
  $('scan').onclick = ()=>run(false);
  $('save').onclick = save;
  $('reset').onclick = ()=>{
    report = null;
    $('categories').replaceChildren();
    $('review').hidden = true;
    $('rows').replaceChildren();
    $('search').value = '';
    $('start').hidden = false;
    message();
    window.scrollTo(0,0);
  };
}
