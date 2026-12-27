// Offline smoke test for the generated single-file replay. Node 18+.
const fs=require('fs'), vm=require('vm'), crypto=require('crypto'), assert=require('assert').strict;
const html=fs.readFileSync(process.argv[2]==='-'?0:process.argv[2],'utf8');
const scripts=[...html.matchAll(/<script[^>]*>([\s\S]*?)<\/script>/g)].map(m=>m[1]);
assert.equal(scripts.length,2);
const digest=crypto.createHash('sha256').update(scripts[1]).digest('base64');
assert(html.includes("script-src 'sha256-"+digest+"'"));
assert(!/@@\w+@@|<iframe |file:\/\/|https?:\/\/|<script src=/i.test(html));
const payload=JSON.parse(scripts[0]);
if(process.argv[3]) assert.equal(payload.sha,process.argv[3].toUpperCase());
const byId=new Map();
class Element {
  constructor(tag='div'){
    this.tag=tag;this.attrs={};this.events={};this.style={};this.className='';
    this.children=[];this.txt='';this.disabled=false;
    const classes=new Set();
    this.classList={contains:x=>classes.has(x),add:x=>classes.add(x),remove:x=>classes.delete(x)};
  }
  append(...nodes){for(const n of nodes){n.parent=this;this.children.push(n);}}
  replaceChildren(...nodes){this.txt='';this.children=[];this.append(...nodes);}
  set textContent(t){this.txt=String(t);this.children=[];}
  get textContent(){return this.txt+this.children.map(c=>c.textContent).join('');}
  set disabled(value){
    this.inactive=!!value;
    if(value && document.activeElement===this)document.activeElement=document.body;
  }
  get disabled(){return this.inactive;}
  setAttribute(k,v){this.attrs[k]=String(v);}
  removeAttribute(k){delete this.attrs[k];}
  addEventListener(k,fn){this.events[k]=fn;}
  remove(){if(this.parent)this.parent.children=this.parent.children.filter(c=>c!==this);}
  focus(){document.activeElement=this;}
  scrollIntoView(){}
  click(){if(!this.disabled){this.focus();this.events.click?.();}}
}
for(const match of html.matchAll(/\sid="([^"]+)"/g)){
  assert(!byId.has(match[1]));byId.set(match[1],new Element());
}
const get=k=>{assert(byId.has(k),k);return byId.get(k);};
const panel=html.match(/<aside id="panel"[^>]*>([\s\S]*?)<\/aside>/)[1];
const controls=[...panel.matchAll(/<button[^>]*\sid="([^"]+)"/g)].map(m=>get(m[1]));
get('panel').querySelectorAll=selector=>{
  assert.equal(selector,'button:not(:disabled)');
  return controls.filter(b=>!b.disabled);
};
get('data').textContent=scripts[0];
const document={body:new Element(),getElementById:get,createElement:t=>new Element(t),events:{},addEventListener(k,f){this.events[k]=f;}};
const media={matches:false,addEventListener(k,f){this[k]=f;}};
let download;
const env={document,window:{matchMedia:()=>media},URL:{createObjectURL(blob){download=blob;return 'blob:';},revokeObjectURL(){}},Blob,setTimeout:f=>f()};
vm.runInNewContext(scripts[1],env,{timeout:3000});
const send=(key,shiftKey=false)=>{
  let stopped=false;
  document.events.keydown({key,shiftKey,preventDefault(){stopped=true;}});
  return stopped;
};
const active=(btn,v)=>assert.equal(btn.attrs['aria-pressed'],String(v));
const value=id=>get(id).textContent;
const same=(n,v)=>n===v?String(n):n+' → '+v;
const names={Strike_R:'打击',Defend_R:'防御',Bash:'痛击',Cleave:'顺劈斩','Iron Wave':'铁斩波','Shrug It Off':'耸肩无视',Anger:'愤怒',Dazed:'晕眩',END:'结束回合',ROOT:'开局'};
const action=f=>names[f.card]+(f.target<0?'':' → '+['左','中','右'][f.target]);
const intent=e=>({'-1':'已击败',0:'加入晕眩',9:'攻击 9'})[e.attack];
const buttons=()=>get('turns').children.flatMap(row=>row.children[1].children);
async function checkCSV(log){
  assert.equal(download.type,'text/csv;charset=utf-8');
  const bytes=Buffer.from(await download.arrayBuffer());
  assert.equal(bytes.subarray(0,3).toString('hex'),'efbbbf');
  const lines=bytes.subarray(3).toString('utf8').split('\r\n');
  assert.equal(lines.length,log.length+1);
  const header=['步骤','出牌回合','操作','结算后回合','生命','格挡','能量','左哨卫','中哨卫','右哨卫','结算后手牌',
                '抽牌顺序','弃牌堆（底至顶）','消耗堆（底至顶）','左哨卫人工制品','中哨卫人工制品','右哨卫人工制品',
                '左哨卫意图','中哨卫意图','右哨卫意图'];
  const row=cells=>cells.map(c=>'"'+c+'"').join(',');
  const pile=cards=>cards.map(id=>names[id]).join(' / ');
  assert.equal(lines[0],row(header));
  log.forEach((f,i)=>{
    const [l,m,r]=f.enemies;
    assert.equal(lines[i+1],row([i,i?log[i-1].turn:f.turn,action(f),f.turn,f.hp,f.block,f.energy,
      l.hp,m.hp,r.hp,pile(f.hand),pile([...f.draw].reverse()),pile(f.discard),pile(f.exhaust),
      l.artifact,m.artifact,r.artifact,intent(l),intent(m),intent(r)]),'CSV step '+i);
  });
}
async function main(){
  assert.equal(value('digest'),payload.sha);
  active(get('opt'),true);
  assert.equal(value('optScore'),payload.opt.at(-1).hp+' HP');
  assert.equal(value('baseScore'),payload.base.at(-1).hp+' HP');
  for(const side of ['opt','base']){
    get(side).click();get('start').click();
    get('post').click();assert(!get('start').disabled);get('start').click();
    active(get('pre'),true);
    const log=payload[side];
    assert(get('previous').disabled);send('ArrowLeft');
    assert.equal(log.length-1,buttons().length);
    assert.equal(get('turns').children.length,log.at(-1).turn);
    for(let i=1;i<log.length;i++){
      const before=log[i-1], after=log[i];
      if(i>1)send('ArrowRight');
      assert.equal(value('current'),action(after)+(after.card==='END'?'　进入第 '+after.turn+' 回合':''));
      assert.equal(value('life'),same(before.hp,after.hp));
      assert.equal(value('mana'),same(before.energy,after.energy));
      assert.equal(value('shield'),same(before.block,after.block));
      assert.equal(value('position'),'第 '+before.turn+' 回合　·　步骤 '+i+' / '+(log.length-1));
      assert.equal(buttons().filter(b=>b.attrs['aria-current']==='step').length,1);
      assert.equal(buttons()[i-1].attrs['aria-current'],'step');
      assert.equal(get('monsters').children.length,3);
      for(let j=0;j<3;j++){
        const old=before.enemies[j],now=after.enemies[j],enemy=get('monsters').children[j];
        assert.equal(enemy.className.includes('active'),j===after.target);
        assert.deepEqual(enemy.children[0].children.map(c=>c.textContent),
          [['左侧','中间','右侧'][j],same(old.hp,now.hp),same(old.artifact,now.artifact),same(intent(old),intent(now))]);
      }
      const candidates=before.hand.map((c,i)=>i).filter(i=>before.hand[i]===after.card &&
        before.hand.filter((_,n)=>n!==i).join(',')===after.hand.slice(0,before.hand.length-1).join(','));
      for(const [state,k] of [[before,'pre'],[after,'post']]){
        get(k).click();active(get(k),true);
        assert.deepEqual(get('hand').children.map(c=>c.children[1].textContent),state.hand.map(c=>names[c]));
        assert.deepEqual(get('hand').children.flatMap((c,j)=>c.className.includes('pick')?[j]:[]),
          k==='pre' && candidates.length===1?candidates:[]);
        if(k==='pre' && candidates.length>1)assert(value('selectionNote').includes('无法唯一确认'));
        for(const id of ['draw','discard','exhaust']){
          get(id).click();active(get(id),true);
          const cards=state[id].slice();
          if(id==='draw')cards.reverse();
          assert.deepEqual(get('stackCards').children.map(c=>c.children[1].textContent),cards.map(c=>names[c]));
        }
      }
    }
    assert(get('next').disabled);send('ArrowRight');
    assert(get('next').disabled);
    get('save').click();
    await checkCSV(log);
    buttons()[0].click();assert(get('previous').disabled);
    get('next').click();assert(!get('previous').disabled);get('back').click();assert(get('previous').disabled);
    console.log('PASS',side,log.length-1,'steps,',log.at(-1).turn,'turns, CSV and all ordered piles');
  }
  media.matches=true;
  buttons()[1].click();
  assert(document.body.classList.contains('open'));
  assert.equal(get('panel').attrs['role'],'dialog');
  assert.equal(document.activeElement,get('close'));
  assert(!send('Tab')); // ordinary Tab inside the panel is handled by the browser
  get('forward').click();
  assert.equal(buttons()[2].attrs['aria-current'],'step');
  get('exhaust').focus();
  assert(send('Tab'));assert.equal(document.activeElement,get('back'));
  assert(send('Tab',true));assert.equal(document.activeElement,get('exhaust'));
  document.body.focus();
  assert(send('Tab',true));assert.equal(document.activeElement,get('exhaust'));
  for(let i=3;i<buttons().length;i++)get('forward').click();
  assert(get('forward').disabled);assert.equal(document.activeElement,get('back'));
  for(let i=1;i<buttons().length;i++)get('back').click();
  assert(get('back').disabled);assert.equal(document.activeElement,get('forward'));
  document.body.focus();
  assert(send('Tab'));assert.equal(document.activeElement,get('forward'));
  assert(send('Tab',true));assert.equal(document.activeElement,get('exhaust'));
  assert(send('Tab'));assert.equal(document.activeElement,get('forward'));
  send('Escape');
  assert(!document.body.classList.contains('open'));
  assert.equal(document.activeElement,buttons()[1]);
  get('detail').click();get('close').click();
  assert(!document.body.classList.contains('open'));
  assert.equal(document.activeElement,get('detail'));
  console.log('PASS keyboard, mobile side panel, Tab / Shift+Tab, end stops and restore focus');
}
main().catch(e=>{console.error(e);process.exitCode=1;});
