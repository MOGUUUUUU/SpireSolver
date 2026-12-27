// Optional Node 18+ smoke test for our locally built report. Uses a small DOM
// shim to exercise events and CSV export. It cannot check visual layout.
const fs=require('fs'),vm=require('vm'),assert=require('assert'),crypto=require('crypto');
const html=fs.readFileSync(process.argv[2]||'dist/benchmark-040.html','utf8');
const nodes=new Map();
class Tag {
 constructor(tag){this.tag=tag;this.attrs={};this.children=[];this.events={};this.style={};this.text="";this.value="";}
 set id(v){nodes.set(v,this);this.idx=v}
 get id(){return this.idx}
 get textContent(){return this.text+this.children.map(c=>c.textContent).join('')}
 set textContent(v){this.text=String(v);this.children=[]}
 append(...xs){for(const x of xs){x.parent=this;this.children.push(x)}}
 replaceChildren(...xs){this.children=[];this.text="";this.append(...xs)}
 setAttribute(k,v){this.attrs[k]=v}
 getAttribute(k){return this.attrs[k]}
 addEventListener(t,f){this.events[t]=f}
 click(){this.events.click?.()}
 after(node){node.parent=this.parent;this.parent.children.splice(this.parent.children.indexOf(this)+1,0,node)}
 remove(){this.parent.children.splice(this.parent.children.indexOf(this),1);if(this.id)nodes.delete(this.id)}
}
const document={body:new Tag('body'),getElementById:id=>nodes.get(id),createElement:t=>new Tag(t),createTextNode:t=>{const n=new Tag('#text');n.textContent=t;return n}};
const get=id=>{assert(nodes.has(id),id);return document.getElementById(id)};
for(const id of html.matchAll(/\sid="([^"]+)"/g)){const e=new Tag('fake');e.id=id[1]}
const parts=[...html.matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)];assert.equal(parts.length,2);
const csp=crypto.createHash('sha256').update(parts[1][1]).digest('base64');
assert(html.includes("script-src 'sha256-"+csp+"'"));
assert(!/<script src=|<iframe |https?:\/\//i.test(html));
get('payload').textContent=parts[0][1];
let downloaded=null;
vm.runInNewContext(parts[1][1], {document,URL:{createObjectURL(blob){downloaded=blob;return "blob:"},revokeObjectURL(){}},Blob,setTimeout:f=>f()});
const payload=JSON.parse(parts[0][1]);
const primaryRows=payload.groups.find(g=>g.id==="full").keys.flatMap(k=>payload.runs[k].rows);
const total=(rows,p,k)=>rows.reduce((sum,r)=>sum+r[p][k],0);
const ratioFor=rows=>{
    const base=total(rows,"b","us"),opt=total(rows,"o","us");
    const value=(base/opt).toLocaleString("zh-CN",{minimumFractionDigits:2,maximumFractionDigits:2});
    const limit=Number(value.replaceAll(",",""));
    const below=(limit===100||limit===1000)&&base<limit*opt;
    return (below?"＜":"")+value+"×";
};
const winsFor=rows=>total(rows,"b","win")+" → "+total(rows,"o","win");
const set=(id,value)=>{const e=get(id);e.value=value;e.events[id==='query'?'input':'change']()};
const count=()=>Number(get("count").textContent.replace(',','').split(" ")[0]);
console.log('primary',count(),get("ratio").textContent,get("wins").textContent);
assert.equal(count(),692);
assert.equal(get("ratio").textContent,ratioFor(primaryRows));
assert.equal(get("wins").textContent,winsFor(primaryRows));
assert.equal(get("rows").children.length,20);
get('next').click();assert(get("range").textContent.includes("21"));
get('back').click();assert(get("range").textContent.includes("1"));
const first=get('rows').children[0].children[0].children[0];
first.click();assert(get('line-0').textContent.includes("开局指纹"));assert(get('line-0').textContent.includes(".\\bench.ps1 -Mode "));first.click();assert(!nodes.has('line-0'));
get('old').click();assert.equal(get('hist').children.length,8);
get('new').click();assert.equal(get('new').attrs['aria-pressed'],'true');
get('ranking').children[0].click();assert(count()<692);
get('notice').children[0].click();assert.equal(count(),692);
set('query','史莱姆首领');assert.equal(count(),51);
set('query','');set("result","gain");assert.equal(count(),primaryRows.filter(p=>!p.b.win&&p.o.win).length);
set("result","both");assert.equal(count(),primaryRows.filter(p=>p.b.win&&p.o.win).length);
set("result","paused");assert.equal(count(),primaryRows.filter(p=>!p.o.win&&p.paused&&['phase','attrition'].includes(p.o.path)).length);
get('reset').click();
set('speed','100');assert.equal(count(),primaryRows.filter(p=>p.b.us>=100*p.o.us).length);set("speed","1000");assert.equal(count(),primaryRows.filter(p=>p.b.us>=1000*p.o.us).length);get("reset").click();
get('sort-speed').children[0].click();assert.equal(get('sort-speed').attrs['aria-sort'],'descending');
get('sort-speed').children[0].click();assert.equal(get('sort-speed').attrs['aria-sort'],'ascending');
get('reset').click();set('round','first');assert.equal(count(),71);assert.equal(get('ratio').textContent,ratioFor(primaryRows.filter(p=>!p.rep)));
set('query','zzz');assert(get('board').hidden && get('export').disabled);get('clear').click();assert.equal(count(),692);
const expected={
    challenge:440,holdout:440,validation:440,crosscheck:440,shuffle:440,pooled:3332,
    varied:340,catalog:100,"run/complex-time":20,"run/time":48,"run/complex-continue":50,
    "run/holdout-guards":10,"run/holdout-midfight":170,"run/validation-midfight":170,
    "run/crosscheck-midfight":170,"run/crosscheck-guards":10,
    "run/shuffle-midfight":170,"run/shuffle-guards":10,
    "run/catalog":100,"run/sentries":100,full:692
};
for(const [id,n] of Object.entries(expected)){
    set('source',id);
    assert.equal(count(),n,id);
    const group=payload.groups.find(g=>g.id===id);
    if(group){
        const rows=group.keys.flatMap(k=>payload.runs[k].rows);
        assert.equal(get("ratio").textContent,ratioFor(rows),id);
        assert.equal(get("wins").textContent,winsFor(rows),id);
    }
}
for(const [key,unit] of Object.entries(payload.runs)){for(const p of unit.rows){assert(p.replay.includes(" -Only "+p.case+" "));assert.equal(p.replay.includes("-ContinueNoWin"),unit.auto);assert.equal(p.replay.includes("-VaryDecks"),!!p.deck);assert(p.replay.endsWith(" -Trace"))}}
get('export').click();downloaded.text().then(text=>{assert.equal(text.trim().split(/\r?\n/).length,693);console.log('PASS interactive controls, grouped scopes and export')});
