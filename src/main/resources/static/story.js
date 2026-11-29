/* ParaQ StoryMode 1.0 — four decisions, three endings, safe optional AI and deterministic demo. */
'use strict';
let storySession=null, storyBusy=false, storyBook=0;
const storyI18n={
 kk:{name:'Менің жолым',sub:'Ромеоның шешімдерін сен қабылдайсың',intro:'III акт · 1-көрініс',new:'Жаңа оқиға',resume:'Жалғастыру',day:'Бүгінгі қалған ойын',demo:'Демо мәтін',ai:'AI мәтіні',choice:'Қандай шешім қабылдайсың?',peace:'Келісімге келуге тырысамын',confront:'Тибальтқа қарсы тұрамын',leave:'Меркуционы алып кетемін',custom:'Өз шешімімді жазамын',customHint:'Не істегің келетінін 5–220 таңбамен жаз',confirm:'Шешімді қабылдау',thinking:'Оқиға жалғасуда...',finish:'Оқиға аяқталды',again:'Қайта бастау',compare:'Түпнұсқамен салыстыру',original:'Шекспирдің түпнұсқасында Меркуцио Тибальттың қолынан қаза табады. Ромео Тибальтты өлтіреді, Веронадан қуылады; кейін түсінбеушілік пен отбасылар жаулығы екі ғашықтың өліміне апарады.',moral:'Барлық аяқталудың ортақ ойы: отбасылар арасындағы өшпенділік кінәсіз адамдарға ауыр зардап әкеледі.',noSessions:'Бұрынғы өту жоқ',limit:'Күндік лимит біткен. Ертең жаңадан баста.',title:'StoryMode · Ромео мен Джульетта',endings:{TRAGIC:'Трагедиялық аяқталу',SEPARATION:'Аман қалу, бірақ айырылысу',RECONCILIATION:'Құрбандық арқылы татуласу'}},
 ru:{name:'Мой путь',sub:'Твои решения меняют судьбу Ромео',intro:'Акт III · Сцена 1',new:'Новая история',resume:'Продолжить',day:'Попыток на сегодня',demo:'Демо-сцена',ai:'AI-сцена',choice:'Что ты сделаешь?',peace:'Попробую примирить стороны',confront:'Выступлю против Тибальта',leave:'Уведу Меркуцио',custom:'Напишу своё действие',customHint:'Опиши действие, от 5 до 220 символов',confirm:'Подтвердить выбор',thinking:'История продолжается...',finish:'История завершена',again:'Начать заново',compare:'Сравнить с оригиналом',original:'В оригинале Шекспира Тибальт убивает Меркуцио, Ромео убивает Тибальта и оказывается изгнан. Семейная вражда и трагическое недоразумение приводят к гибели обоих влюблённых.',moral:'Общий смысл любого финала: семейная ненависть причиняет боль невинным людям.',noSessions:'Предыдущих прохождений нет',limit:'Лимит на сегодня исчерпан. Начни завтра.',title:'StoryMode · Ромео и Джульетта',endings:{TRAGIC:'Трагический финал',SEPARATION:'Выжили, но расстались',RECONCILIATION:'Примирение ценой потерь'}},
 en:{name:'My path',sub:'Your decisions shape Romeo’s fate',intro:'Act III · Scene 1',new:'New story',resume:'Continue',day:'Playthroughs left today',demo:'Demo scene',ai:'AI scene',choice:'What will you do?',peace:'Try to make peace',confront:'Confront Tybalt',leave:'Lead Mercutio away',custom:'Write my own action',customHint:'Describe an action, 5–220 characters',confirm:'Confirm decision',thinking:'Continuing the story...',finish:'Story finished',again:'Start again',compare:'Compare with the original',original:'In Shakespeare’s play, Tybalt kills Mercutio, Romeo kills Tybalt and is banished. The family feud and a tragic misunderstanding lead to the death of both lovers.',moral:'Every ending preserves the core lesson: a family feud harms innocent people.',noSessions:'No previous playthroughs',limit:'Daily limit reached. Start another one tomorrow.',title:'StoryMode · Romeo and Juliet',endings:{TRAGIC:'Tragic ending',SEPARATION:'Survival but separation',RECONCILIATION:'Costly reconciliation'}}
};
const sl=()=>storyI18n[state.lang]||storyI18n.kk;
const storyLanguageLabels={kk:'Қазақша',ru:'Русский',en:'English'};
function storyDialog(){return document.getElementById('story-dialog')}
function storyNote(txt){document.getElementById('story-notice').textContent=txt||''}
async function storyOpen(book=0){
 if(!isLogged()){openAuth();return}
 storyBook=book;dialogClose('book-dialog');storySession=null;storyDialog().showModal();
 await storyMenu();
}
async function storyMenu(){
 if(storyBusy)return;
 const root=document.getElementById('story-main');
 root.innerHTML=`<div class="story-loading">${esc(t('loading'))}</div>`;storyNote('');
 try{
  const status=await api('/api/story/status');const d=sl();
  root.innerHTML=`<div class="story-kicker">PARAQ STORY ENGINE · ${esc(d.intro)}</div><h2>${esc(d.name)}</h2><p class="story-lead">${esc(d.sub)}</p>
  <div class="story-welcome"><div><small>${esc(d.day)}</small><strong>${status.remaining} / ${status.dailyLimit}</strong></div><div><small>ENGINE</small><strong>${status.aiAvailable?'AI + DEMO':'DEMO'}</strong></div></div>
  <label class="story-label">Тіл / Язык / Language<select id="story-start-lang">${Object.keys(storyLanguageLabels).map(k=>`<option value="${k}" ${k===state.lang?'selected':''}>${storyLanguageLabels[k]}</option>`).join('')}</select></label>
  <button class="story-cta" type="button" id="story-new" ${status.remaining<=0?'disabled':''}>✦ ${esc(d.new)}</button>
  ${status.remaining<=0?`<p class="story-muted">${esc(d.limit)}</p>`:''}
  <div class="story-history"><h3>${esc(d.resume)}</h3>${status.sessions.length?status.sessions.map(s=>`<button class="story-history-row" data-session-id="${Number(s.id)}"><span>${esc(storyLanguageLabels[s.lang]||s.lang)} · ${Number(s.step)}/4</span><span>${s.status==='FINISHED'?esc(d.endings[s.ending]||d.finish):esc(d.resume)} ↗</span></button>`).join(''):`<p class="story-muted">${esc(d.noSessions)}</p>`}</div>`;
  document.getElementById('story-new')?.addEventListener('click',async()=>{
   if(storyBusy)return;storyBusy=true;storyNote(d.thinking);
   try{storySession=await api('/api/story/start',{method:'POST',body:{lang:document.getElementById('story-start-lang').value}});storyScreen()}catch(e){storyNote(e.message)}finally{storyBusy=false}
  });
  root.querySelectorAll('[data-session-id]').forEach(b=>b.addEventListener('click',async()=>{try{storySession=await api('/api/story/'+b.dataset.sessionId);storyScreen()}catch(e){storyNote(e.message)}}));
 }catch(e){root.textContent=e.message}
}
function storyScreen(){
 if(!storySession)return;const d=storyI18n[storySession.lang]||sl(),s=storySession,finished=s.status==='FINISHED';
 const root=document.getElementById('story-main');storyNote('');
 const chapters=s.chapters||[];
 let scenes=`<article class="story-scene"><span class="story-chapter">${esc(d.intro)} · Шекспир әлемі</span><p>${esc(s.initial)}</p></article>`;
 for(const ch of chapters){scenes+=`<article class="story-scene"><span class="story-chapter">${Number(ch.step)} / 4 · ${esc(ch.engine==='AI'?d.ai:d.demo)}</span><p class="story-p">${esc(ch.scene)}</p><p class="story-decision">↳ ${esc(ch.choice_label)}</p></article>`;}
 const endings=finished?`<section class="story-end"><span>✦ FINIS ✦</span><h2>${esc(d.endings[s.ending]||d.finish)}</h2><p>${esc(d.moral)}</p><details><summary>${esc(d.compare)}</summary><p>${esc(d.original)}</p></details><button type="button" class="story-cta" id="story-again">${esc(d.again)}</button></section>`:'';
 root.innerHTML=`<div class="story-kicker">${esc(d.title)}</div><div class="story-progress">${[1,2,3,4].map(n=>`<span class="${n<=Number(s.step)?'done':''}"></span>`).join('')}</div><div class="story-scenes">${scenes}</div>
 ${finished?endings:`<section class="story-choice-box"><h3>${esc(d.choice)} <small>${s.step+1} / 4</small></h3>
 <form id="story-choice-form"><label class="story-choice"><input type="radio" name="choice" value="peace" checked><span>${esc(d.peace)}</span></label><label class="story-choice"><input type="radio" name="choice" value="confront"><span>${esc(d.confront)}</span></label><label class="story-choice"><input type="radio" name="choice" value="leave"><span>${esc(d.leave)}</span></label><label class="story-choice"><input type="radio" name="choice" value="custom"><span>${esc(d.custom)}</span></label>
 <textarea id="story-custom" placeholder="${esc(d.customHint)}" maxlength="220" minlength="5" hidden></textarea><button type="submit" class="story-cta">${esc(d.confirm)}</button></form></section>`}`;
 root.querySelectorAll('input[name="choice"]').forEach(input=>input.addEventListener('change',()=>{const chosen=root.querySelector('input[name="choice"]:checked');const custom=document.getElementById('story-custom');custom.hidden=chosen?.value!=='custom';custom.required=!custom.hidden;}));
 if(!finished){document.getElementById('story-choice-form').addEventListener('submit',storyChoose)}
 else {document.getElementById('story-again').addEventListener('click',storyMenu)}
 root.lastElementChild.scrollIntoView({behavior:'smooth',block:'nearest'});
}
async function storyChoose(e){
 e.preventDefault();if(storyBusy||!storySession)return;
 const c=e.target.elements.choice.value;const own=document.getElementById('story-custom').value.trim();
 if(c==='custom'&&(own.length<5||own.length>220)){storyNote('5–220');return}
 storyBusy=true;const btn=e.target.querySelector('[type="submit"]');btn.disabled=true;btn.textContent='… '+(storyI18n[storySession.lang]||sl()).thinking;
 try{storySession=await api(`/api/story/${storySession.id}/choice`,{method:'POST',body:{choice:c,custom:own}});storyScreen()}
 catch(err){storyNote(err.message);btn.disabled=false;btn.textContent=sl().confirm}
 finally{storyBusy=false}
}
function storyClose(){storyDialog().close();storySession=null;storyNote('')}
document.getElementById('story-close').addEventListener('click',storyClose);
document.getElementById('story-back').addEventListener('click',storyMenu);
