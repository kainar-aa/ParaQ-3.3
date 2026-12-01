'use strict';
/* ParaQ Passport + Quest + Time Capsule. Isolated from the StoryMode module. */
(function(){
 const language={
  kk:{badge:'ОҚЫРМАН ПАСПОРТЫ',heading:'Сенің оқу әлемің',lead:'Оқу, кітапты қайтару және жеке болжамдар бір жерде сақталады.',level:'Деңгей',xp:'Жиналған XP',done:'Аяқталған кітап',quest:'Орындалған миссия',next:'Келесі деңгейге',quests:'Оқу миссиялары',questSub:'Миссиялар бұрынғы оқу әрекеттерің арқылы автоматты орындалады.',capsule:'Time Capsule',capsuleSub:'Кітаптың аяқталуы туралы болжам жаз. Оқуды аяқтағанда ғана хат ашылады.',select:'Кітапты таңда',prediction:'Кітап қалай аяқталады деп ойлайсың?',placeholder:'Мысалы, соңында басты кейіпкер өз қатесін түсінеді деп ойлаймын...',save:'Болжамды сақтау',saved:'Болжам сақталды! Кітапты аяқтаған кезде ашылады.',locked:'🔒 Болжам жасырылған · кітапты аяқтағанда ашылады',opened:'🔓 Болжам ашылды',completed:'Бұл кітап аяқталған. Жаңа болжам жазуға кеш.',already:'Бұл кітапқа болжам жазылып қойған.',empty:'Әзірге кітап жоқ.',back:'Каталогқа өту',guest:'Алдымен аккаунтқа кір.',err:'Мәліметті алу мүмкін болмады.',explain:'Аяқталған кітап: онлайн оқу 100% немесе кітапханадан алған кітапты қайтару.',titles:{start:'Алғашқы қадам',favorites:'Бір кітапты таңдаулыларға қос',review:'Алғашқы пікір',finish:'Бір кітапты аяқта',returned:'Қағаз кітапты қайтар',capsule:'Болжам жаз',reveal:'Болжамды аш',explorer:'Үш кітапты зертте',collector:'Екі кітапты аяқта'}},
  ru:{badge:'ПАСПОРТ ЧИТАТЕЛЯ',heading:'Твой мир чтения',lead:'Чтение, возвраты книг и личные предсказания — в одном месте.',level:'Уровень',xp:'Собрано XP',done:'Книг завершено',quest:'Миссий выполнено',next:'До следующего уровня',quests:'Миссии чтения',questSub:'Миссии выполняются автоматически на основе реальных действий на сайте.',capsule:'Time Capsule',capsuleSub:'Запиши прогноз концовки. Он откроется только после завершения книги.',select:'Выбери книгу',prediction:'Как, по-твоему, закончится книга?',placeholder:'Например, герой поймет свою ошибку в финале...',save:'Сохранить прогноз',saved:'Прогноз сохранён! Откроется после завершения книги.',locked:'🔒 Прогноз скрыт · откроется после завершения книги',opened:'🔓 Прогноз открыт',completed:'Книга уже завершена. Делать прогноз поздно.',already:'Для этой книги прогноз уже записан.',empty:'Пока нет книг.',back:'Открыть каталог',guest:'Сначала войди в аккаунт.',err:'Не удалось загрузить данные.',explain:'Книга считается завершённой при 100% чтения онлайн или возврате бумажной книги.',titles:{start:'Первый шаг',favorites:'Добавь книгу в избранное',review:'Первый отзыв',finish:'Заверши одну книгу',returned:'Верни бумажную книгу',capsule:'Запиши прогноз',reveal:'Открой прогноз',explorer:'Исследуй три книги',collector:'Заверши две книги'}},
  en:{badge:'READER PASSPORT',heading:'Your reading world',lead:'Reading, physical returns and your predictions, all in one place.',level:'Level',xp:'XP earned',done:'Books completed',quest:'Quests completed',next:'Until next level',quests:'Reading quests',questSub:'Quests complete automatically using your real library activity.',capsule:'Time Capsule',capsuleSub:'Write your prediction. It is revealed only after finishing the book.',select:'Choose a book',prediction:'How do you think the book will end?',placeholder:'For example, the main character will recognize their mistake...',save:'Save prediction',saved:'Prediction saved! It will unlock when the book is finished.',locked:'🔒 Prediction sealed · unlocks after finishing the book',opened:'🔓 Prediction opened',completed:'You already finished this book. It is too late to predict.',already:'You already wrote a prediction for this book.',empty:'No books yet.',back:'Go to catalog',guest:'Please log in first.',err:'Could not load data.',explain:'A book is completed after 100% online reading or returning a borrowed physical copy.',titles:{start:'First step',favorites:'Add a favorite',review:'First review',finish:'Finish a book',returned:'Return a physical book',capsule:'Write a prediction',reveal:'Reveal a prediction',explorer:'Explore three books',collector:'Finish two books'}}
 };
 const icons={start:'◈',favorites:'♥',review:'✎',finish:'✓',returned:'↩',capsule:'✉',reveal:'✧',explorer:'⌕',collector:'★'};
 const $=id=>document.getElementById(id);
 let snapshot=null,selectedBook=0,renderSerial=0;
 const txt=()=>language[state.lang]||language.kk;
 const name=b=>b['title_'+state.lang]||b.title;
 const escapeHtml=s=>String(s??'').replace(/[&<>"']/g,ch=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[ch]));
 async function render(){
   const root=$('passport-content');if(!root)return;
   if(!isLogged()){root.innerHTML=`<div class="panel">${escapeHtml(txt().guest)} <button class="primary-btn" data-action="auth">${escapeHtml(t('login'))}</button></div>`;return}
   const ticket=++renderSerial;
   root.innerHTML='<div class="panel" role="status">···</div>';
   try{const result=await api('/api/passport/status');if(ticket!==renderSerial)return;snapshot=result;draw()}
   catch(e){if(ticket===renderSerial)root.innerHTML=`<div class="panel" role="alert">${escapeHtml(txt().err)}: ${escapeHtml(e.message)}</div>`}
 }
 function draw(){
   if(!snapshot)return;
   const d=txt();const books=snapshot.books||[];
   if(!books.some(b=>Number(b.id)===selectedBook)){selectedBook=Number(books.find(b=>!b.finished&&!b.capsule_exists)?.id||books[0]?.id||0)}
   const pct=Math.round(100*snapshot.progressInLevel/snapshot.levelSize);
   const selected=books.find(b=>Number(b.id)===selectedBook);
   const cards=snapshot.quests.map(q=>`<article class="pq-quest ${q.done?'pq-done':''}"><div class="pq-quest-icon" aria-hidden="true">${icons[q.key]||'◆'}</div><div class="pq-quest-copy"><strong>${escapeHtml(d.titles[q.key]||q.key)}</strong><div class="pq-quest-progress"><span style="width:${Math.min(100,Math.round(100*q.current/q.target))}%"></span></div><small>${q.current}/${q.target} · +${q.xp} XP</small></div><span class="pq-quest-status" aria-label="${q.done?'Complete':'In progress'}">${q.done?'✓':'○'}</span></article>`).join('');
   const options=books.map(b=>`<option value="${Number(b.id)}" ${Number(b.id)===selectedBook?'selected':''}>${escapeHtml(name(b))}</option>`).join('');
   let body='';
   if(!selected)body=`<p>${escapeHtml(d.empty)}</p><button class="secondary-btn" data-nav="catalog">${escapeHtml(d.back)}</button>`;
   else if(selected.capsule_exists&&selected.capsule_open)body=`<div class="pq-unlocked"><div class="pq-lock-icon">✉</div><strong>${escapeHtml(d.opened)}</strong><blockquote>${escapeHtml(selected.prediction)}</blockquote></div>`;
   else if(selected.capsule_exists)body=`<div class="pq-locked"><span aria-hidden="true">⌛</span><strong>${escapeHtml(d.locked)}</strong></div>`;
   else if(selected.finished)body=`<div class="pq-locked">${escapeHtml(d.completed)}</div>`;
   else body=`<form id="passport-capsule-form" class="pq-capsule-form"><label for="pq-prediction">${escapeHtml(d.prediction)}</label><textarea id="pq-prediction" required minlength="10" maxlength="800" rows="4" placeholder="${escapeHtml(d.placeholder)}"></textarea><div class="pq-form-foot"><small id="pq-charcount">0 / 800</small><button class="primary-btn" type="submit">${escapeHtml(d.save)}</button></div></form>`;
   $('passport-content').innerHTML=`<div class="pq-hero"><div class="pq-hero-top"><div><span class="pq-overline">✦ ${escapeHtml(d.badge)}</span><h2>${escapeHtml(d.heading)}</h2><p>${escapeHtml(d.lead)}</p></div><div class="pq-level"><span>${escapeHtml(d.level)}</span><b>${snapshot.level}</b></div></div><div class="pq-stats"><div><strong>${snapshot.xp}</strong><small>${escapeHtml(d.xp)}</small></div><div><strong>${snapshot.finished}</strong><small>${escapeHtml(d.done)}</small></div><div><strong>${snapshot.completedQuests}/${snapshot.quests.length}</strong><small>${escapeHtml(d.quest)}</small></div></div><div class="pq-level-progress"><div style="width:${pct}%"></div></div><small class="pq-level-label">${escapeHtml(d.next)}: ${snapshot.nextLevelXp-snapshot.xp} XP</small></div><div class="pq-columns"><section class="panel pq-section"><div class="pq-section-heading"><div><span class="eyebrow">PARAQ QUEST</span><h2>${escapeHtml(d.quests)}</h2><p>${escapeHtml(d.questSub)}</p></div></div><div class="pq-quests">${cards}</div></section><section class="panel pq-section"><div class="pq-section-heading"><div><span class="eyebrow">PARAQ TIME CAPSULE</span><h2>✉ ${escapeHtml(d.capsule)}</h2><p>${escapeHtml(d.capsuleSub)}</p></div></div><div class="pq-capsule-top"><label for="pq-book-select">${escapeHtml(d.select)}</label><select id="pq-book-select">${options}</select></div><div id="pq-capsule-body">${body}</div><p class="pq-info">${escapeHtml(d.explain)}</p></section></div>`;
   const selector=$('pq-book-select');if(selector)selector.addEventListener('change',e=>{selectedBook=Number(e.target.value);draw()});
   const textarea=$('pq-prediction');if(textarea)textarea.addEventListener('input',e=>{$('pq-charcount').textContent=e.target.value.length+' / 800'});
   const form=$('passport-capsule-form');if(form)form.addEventListener('submit',save);
 }
 async function save(event){
   event.preventDefault();const button=event.target.querySelector('button[type=submit]'),field=$('pq-prediction');
   if(!field||!button)return;button.disabled=true;
   try{await api('/api/passport/capsules/'+selectedBook,{method:'POST',body:{text:field.value}});toast(txt().saved);await render()}
   catch(e){toast(e.message);button.disabled=false}
 }
 window.renderPassport=render;
})();
