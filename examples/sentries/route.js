'use strict';
(() => {
  const data = JSON.parse(document.getElementById('data').textContent);
  const node = id => document.getElementById(id);
  const txt = (id, value) => node(id).textContent = String(value);
  const press = (id, value) => node(id).setAttribute('aria-pressed',String(value));
  const listen = (id, f) => node(id).addEventListener('click',f);
  const make = (type, name, title) => {
    const elem = document.createElement(type);
    if (name) elem.className = name;
    if (title !== undefined) elem.textContent = title;
    return elem;
  };
  const labels = {Strike_R:'打击',Defend_R:'防御',Bash:'痛击',Cleave:'顺劈斩','Iron Wave':'铁斩波',
                  'Shrug It Off':'耸肩无视',Anger:'愤怒',Dazed:'晕眩',END:'结束回合',ROOT:'开局'};
  const positions = ['左','中','右'];
  const piles = {draw:'抽牌',discard:'弃牌',exhaust:'消耗'};
  const variants = ['base','opt'];
  const small = window.matchMedia('(max-width:800px)');
  const name = f => labels[f.card]+(f.target>=0?' → '+positions[f.target]:'');
  const intent = foe => foe.hp<=0?'已击败':foe.attack>0?'攻击 '+foe.attack:'加入晕眩';
  const end = list => list[list.length-1];
  const count = n => n>0?n:0;
  let side='opt', step=1, after=false, pile='draw', currentBtn=null;
  let buttons=[], rows=[];
  const full = () => data[side];
  const group = list => {
    const result=[];
    for(let i=1;i<list.length;i++) {
      const turn = list[i-1].turn;
      if(!result.length || end(result).turn!==turn) result.push({turn, steps:[]});
      end(result).steps.push(i);
    }
    return result;
  };
  const rounds = {base:group(data.base),opt:group(data.opt)};
  const one = (n,v) => n===v ? String(v) : n+' → '+v;
  const chip = (id,index,picked=false) => {
    const f=make('span','face'+(id==='Dazed'?' dim':'')+(picked?' pick':''));
    f.append(make('small','',String(index+1)),make('span','',labels[id]));
    return f;
  };
  function drawPile(f) {
    Object.entries(piles).forEach(([id,title])=>{
      txt(id,title+' '+f[id].length);
      press(id,id===pile);
    });
    const cards=f[pile].slice();
    if(pile==='draw') cards.reverse();
    const target=node('stackCards');
    target.replaceChildren();
    cards.forEach((id,i)=>target.append(chip(id,i)));
    txt('stackNote',cards.length===0?'牌堆为空':pile==='draw'?'按抽取顺序排列，第 1 张在牌堆顶。':'按牌堆底到牌堆顶排列。');
  }
  // Only label a physical card when removing its index is unambiguous.
  function removed(before,f) {
    if(f.card==='END') return [];
    const matches=[];
    before.hand.forEach((id,i)=>{
      if(id!==f.card) return;
      const rest=before.hand.slice(); rest.splice(i,1);
      if(rest.length<=f.hand.length && rest.every((card,k)=>card===f.hand[k])) matches.push(i);
    });
    return matches;
  }
  function inspect() {
    const list=full(), prev=list[step-1], f=list[step], state=after?f:prev;
    const slot=removed(prev,f);
    txt('position','第 '+prev.turn+' 回合　·　步骤 '+step+' / '+(list.length-1));
    txt('current',name(f)+(f.card==='END'?'　进入第 '+f.turn+' 回合':''));
    txt('life',one(prev.hp,f.hp));txt('shield',one(prev.block,f.block));txt('mana',one(prev.energy,f.energy));
    node('life').className=prev.hp>f.hp?'loss':'';
    const monsters=node('monsters'); monsters.replaceChildren();
    prev.enemies.forEach((foe,i)=>{
      const next=f.enemies[i];
      const elem=make('div','enemy'+(foe.hp===0?' gone':'')+(f.target===i?' active':''));
      const tag=make('div','enemyRow');
      const hp=one(foe.hp,next.hp), artifact=one(foe.artifact,next.artifact);
      const move=one(intent(foe),intent(next));
      tag.append(make('span','label',['左侧','中间','右侧'][i]),
                 make('span','score',hp),make('span','artifact',artifact),make('span','intent',move));
      const bar=make('div','rail');bar.setAttribute('aria-hidden','true');
      [foe,next].forEach(e=>{const fill=make('i');fill.style.width=(100*count(e.hp)/e.max)+'%';bar.append(fill);});
      elem.append(tag,bar);
      elem.title=positions[i]+'哨卫，生命 '+hp+'，上限 '+foe.max+'，人工制品 '+artifact+'，意图 '+move;
      monsters.append(elem);
    });
    press('pre',!after);press('post',after);
    node('start').disabled=step===1 && !after;
    txt('handCount','手牌 '+state.hand.length);
    const hand=node('hand');hand.replaceChildren();
    state.hand.forEach((c,i)=>hand.append(chip(c,i,!after&&slot.length===1&&slot[0]===i)));
    let note;
    if(after) note='已结算，显示当前手牌和牌堆。';
    else if(f.card==='END') note='结束回合后结算敌方行动和下一手抽牌。';
    else if(slot.length===1) note='从左数第 '+(slot[0]+1)+' 张。'+(f.card==='Cleave'?'伤害所有存活的哨卫。':'');
    else note='同名牌位无法唯一确认，保留实际出牌名称。';
    txt('selectionNote',note);
    drawPile(state);
  }
  function pick(n,trigger=null,focus=false) {
    step=Math.max(1,Math.min(n,full().length-1));
    // A browser may immediately move focus to body when a button becomes disabled.
    const active=document.activeElement;
    buttons.forEach(([i,b])=>b.setAttribute('aria-current',step===i?'step':'false'));
    rows.forEach(([r,el])=>{el.className='turn'+(r.steps.includes(step)?' chosen':'');});
    ['back','previous'].forEach(id=>node(id).disabled=step===1);
    ['next','forward'].forEach(id=>node(id).disabled=step===full().length-1);
    inspect();
    if(trigger && small.matches) openPanel(trigger);
    else if(document.body.classList.contains('open') && active && active.disabled) {
      const other=node(active===node('forward')?'back':'forward');
      (other.disabled?node('close'):other).focus();
    }
    else if(focus && !document.body.classList.contains('open')) {
      const target=buttons.find(([i])=>i===step)[1];
      target.focus({preventScroll:true});target.scrollIntoView({block:'nearest',inline:'nearest'});
    }
  }
  function openPanel(trigger){
    if(!small.matches || document.body.classList.contains('open')) return;
    currentBtn=trigger;
    document.body.classList.add('open');
    node('panel').setAttribute('role','dialog');node('panel').setAttribute('aria-modal','true');
    node('close').focus();
  }
  function dismiss(){
    if(!document.body.classList.contains('open'))return;
    document.body.classList.remove('open');
    node('panel').removeAttribute('role');node('panel').removeAttribute('aria-modal');
    if(currentBtn) currentBtn.focus();
  }
  function fillRoute(which,selected) {
    side=which;
    const list=full(), last=end(list);
    variants.forEach(id=>press(id,id===side));
    txt('tally','战损 '+(list[0].hp-last.hp)+' 生命　·　0 药水　·　'+(list.length-1)+' 步');
    buttons=[];rows=[];
    const wrapper=node('turns');wrapper.replaceChildren();
    const losses=[];
    rounds[side].forEach(r=>{
      const row=make('div','turn');
      const jump=make('button','which','第 '+r.turn+' 回合');
      jump.title='查看这一回合的第一步';
      jump.addEventListener('click',()=>pick(r.steps[0],jump));
      const actions=make('div','actions');
      r.steps.forEach((i,k)=>{
        const f=list[i];
        const type=f.card==='END'?' end':['Defend_R','Shrug It Off'].includes(f.card)?' skill':'';
        const btn=make('button','act'+type,name(f));
        btn.setAttribute('aria-label','第 '+r.turn+' 回合，第 '+(k+1)+' 步，'+name(f));
        btn.addEventListener('click',()=>pick(i,btn));
        actions.append(btn);buttons.push([i,btn]);
      });
      const head=list[r.steps[0]-1], tail=list[end(r.steps)];
      const lost=head.hp-tail.hp;
      if(lost>0) losses.push('第 '+r.turn+' 回合损失 '+lost+' 点');
      const hp=make('span','hp'+(lost?' wound':tail===last?' finish':''),lost?head.hp+'→'+tail.hp:tail.hp+' HP');
      hp.title='本回合结算后的生命';
      row.append(jump,actions,hp);wrapper.append(row);rows.push([r,row]);
    });
    const summary=node('summary');summary.replaceChildren();
    const gain=end(data.opt).hp-end(data.base).hp;
    const extra=end(data.opt).turn-end(data.base).turn;
    const headline=gain>0 && extra>0?'新版多打 '+extra+' 回合，保住 '+gain+' 点生命。':'先比较终局生命，再看用药和回合数。';
    const tail=losses.length?losses.join('，')+'。':'全程无伤。';
    summary.append(make('b','',headline),make('span','',' '+(side==='opt'?'新版':'基线')+(losses.length?'在':'')+tail+'两条路线都不用药。'));
    pick(selected);
  }
  function switchTo(key) {
    if(key===side)return;
    const turn=full()[step-1].turn;
    const from=rounds[side].find(r=>r.turn===turn);
    const to=rounds[key].find(r=>r.turn===turn);
    let chosen=data[key].length-1;
    if(to) chosen=full()[step].card==='END'?end(to.steps):to.steps[Math.min(from.steps.indexOf(step),to.steps.length-1)];
    fillRoute(key,chosen);
  }
  function download() {
    const list=full();
    const output=[['步骤','出牌回合','操作','结算后回合','生命','格挡','能量','左哨卫','中哨卫','右哨卫','结算后手牌','抽牌顺序','弃牌堆（底至顶）','消耗堆（底至顶）',
                   ...positions.map(p=>p+'哨卫人工制品'),...positions.map(p=>p+'哨卫意图')]];
    const names=cards=>cards.map(c=>labels[c]).join(' / ');
    list.forEach((s,i)=>output.push([i,list[Math.max(i-1,0)].turn,name(s),s.turn,s.hp,s.block,s.energy,
                     ...s.enemies.map(f=>f.hp),names(s.hand),names(s.draw.slice().reverse()),names(s.discard),names(s.exhaust),
                     ...s.enemies.map(f=>f.artifact),...s.enemies.map(intent)]));
    const csv=output.map(row=>row.map(cell=>'"'+String(cell).replace(/"/g,'""')+'"').join(',')).join('\r\n');
    const file=new Blob(['\uFEFF',csv],{type:'text/csv;charset=utf-8'});
    const link=make('a');link.href=URL.createObjectURL(file);link.download='sentries-'+data.seed+'-'+side+'.csv';
    document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(link.href),1200);
  }
  variants.forEach(id=>{
    const result=end(data[id]);txt(id+'Score',result.hp+' HP');txt(id+'Rounds',result.turn+' 回合获胜');
    listen(id,()=>switchTo(id));
  });
  ['previous','back'].forEach(id=>listen(id,()=>pick(step-1)));
  ['next','forward'].forEach(id=>listen(id,()=>pick(step+1)));
  listen('start',()=>{after=false;pick(1);});
  listen('pre',()=>{after=false;inspect();});
  listen('post',()=>{after=true;inspect();});
  Object.keys(piles).forEach(id=>listen(id,()=>{pile=id;inspect();}));
  listen('save',download);listen('close',dismiss);listen('shade',dismiss);listen('detail',()=>openPanel(node('detail')));
  if(small.addEventListener) small.addEventListener('change',dismiss);
  document.addEventListener('keydown',e=>{
    if(e.altKey||e.ctrlKey||e.metaKey)return;
    if(e.key==='Escape') {dismiss();return;}
    if(e.key==='Tab' && document.body.classList.contains('open')){
      const items=[...node('panel').querySelectorAll('button:not(:disabled)')];
      const i=items.indexOf(document.activeElement);
      if(i<0 || i===(e.shiftKey?0:items.length-1)) {
        e.preventDefault();items[e.shiftKey?items.length-1:0].focus();
      }
      return;
    }
    if(!['ArrowLeft','ArrowRight'].includes(e.key))return;
    e.preventDefault();pick(step+(e.key==='ArrowLeft'?-1:1),null,true);
  });
  txt('digest',data.sha);txt('fingerprint',data.root);txt('version','构建 '+data.sha.slice(0,8));
  // Start at the first lethal hit so the reason for the turn's target is visible.
  const keyMove=data.opt.findIndex((f,i)=>i>0 && f.enemies.some((e,j)=>e.hp===0&&data.opt[i-1].enemies[j].hp>0));
  fillRoute('opt',small.matches?1:Math.max(1,keyMove));
})();
