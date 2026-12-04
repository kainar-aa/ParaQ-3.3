'use strict';
/* ParaQ 4.0: distinct role workspaces, support chat, and automatic reader progress. */
(function(){
  const words={
    kk:{contact:'Байланыс',chat:'Чат',admin:'Бас админ',staff:'Кітапханашы',reader:'Оқырман',workspace:'Жұмыс кеңістігі',publicSite:'Оқырман сайты',home:'Басты панель',overdue:'Мерзімі өткендер',stock:'Кітаптар қоры',history:'Жұмыс тарихы',account:'Жеке кабинет',reserved:'Белсенді броньдар',issued:'Берілген кітаптар',returned:'Қайтарылған кітаптар',late:'Күн кешікті',due:'Қайтару күні',remind:'Ескерту жіберу',condition:'Кітап жағдайы',chatHint:'Кітапханаға немесе бас админге хабарлама жазыңыз.',choose:'Сөйлесетін адамды таңдаңыз',search:'Аты-жөні бойынша іздеу',send:'Жіберу',message:'Хабарлама жазыңыз…',older:'Бұрынғы хабарламалар',noMessages:'Әзірге хабарлама жоқ',reset:'Парольді қалпына келтіру',resetHint:'Қазіргі пароль көрсетілмейді. Жаңа парольді енгізіп, өз пароліңізбен растаңыз.',confirmPassword:'Бас админнің қазіргі паролі',newPassword:'Жаңа пароль (6–72 байт)',resetDone:'Пароль өзгертілді',loginHint:'Тек осы рөлдің аккаунтымен кіріңіз.',wrongRole:'Бұл панельге кіруге рұқсат жоқ.',adminHome:'Басқару бөлімін таңдаңыз',adminLead:'Кітаптарды, оқырмандарды және қызметкерлерді басқару.',staffLead:'Кітап беру, қайтару және оқырмандарға көмектесу.',renew:'7 күнге ұзарту',renewUsed:'Ұзартылған',renewExpired:'Кітапханашыға хабарласыңыз',reminded:'Ескерту жіберілді',usernameNew:'Жаңа логин',changeLogin:'Логин өзгерту',relogin:'Өзгеріс сақталды. Қайта кіріңіз.',weekly:'Апталық миссиялар',lifetime:'Бір реттік жетістіктер',weekInfo:'Әр дүйсенбіде жаңарады. Жиналған XP сақталады.',weekly_days:'Кітап оқыған күндер',weekly_minutes:'Кітап оқу (минут)',weekly_books:'Әртүрлі кітап оқу',remaining:n=>`Келесі деңгейге ${n} XP қалды`,empty:'Тізім бос',pdfDone:'Оқуды аяқтау',login:'Кіру',allHistory:'Соңғы 1000 жазба',resetConfirm:'Парольді өзгерту',loginChangeHint:'Логин: 3–40 латын әрпі, сан немесе төменгі сызық.'},
    ru:{contact:'Связь',chat:'Чат',admin:'Главный админ',staff:'Библиотекарь',reader:'Читатель',workspace:'Рабочая область',publicSite:'Сайт читателя',home:'Главная панель',overdue:'Просроченные',stock:'Книжный фонд',history:'История работы',account:'Личный кабинет',reserved:'Активные брони',issued:'Выданные книги',returned:'Возвращённые книги',late:'дн. просрочки',due:'Дата возврата',remind:'Отправить напоминание',condition:'Состояние книги',chatHint:'Напишите библиотекарю или главному администратору.',choose:'Выберите собеседника',search:'Поиск по имени',send:'Отправить',message:'Напишите сообщение…',older:'Предыдущие сообщения',noMessages:'Сообщений пока нет',reset:'Сбросить пароль',resetHint:'Старый пароль недоступен. Введите новый пароль и подтвердите своим паролем.',confirmPassword:'Текущий пароль администратора',newPassword:'Новый пароль (6–72 байта)',resetDone:'Пароль изменён',loginHint:'Войдите с аккаунтом нужной роли.',wrongRole:'Нет доступа к этой панели.',adminHome:'Выберите раздел управления',adminLead:'Управление книгами, читателями и сотрудниками.',staffLead:'Выдача, возврат книг и помощь читателям.',renew:'Продлить на 7 дней',renewUsed:'Продлено',renewExpired:'Свяжитесь с библиотекарем',reminded:'Напоминание отправлено',usernameNew:'Новый логин',changeLogin:'Изменить логин',relogin:'Сохранено. Войдите повторно.',weekly:'Еженедельные миссии',lifetime:'Разовые достижения',weekInfo:'Обновляются каждый понедельник. XP сохраняется.',weekly_days:'Дни чтения',weekly_minutes:'Чтение (минуты)',weekly_books:'Разные книги',remaining:n=>`До следующего уровня осталось ${n} XP`,empty:'Список пуст',pdfDone:'Завершить чтение',login:'Войти',allHistory:'Последние 1000 записей',resetConfirm:'Изменить пароль',loginChangeHint:'Логин: 3–40 латинских букв, цифр или подчёркиваний.'},
    en:{contact:'Contact',chat:'Chat',admin:'Administrator',staff:'Librarian',reader:'Reader',workspace:'Workspace',publicSite:'Reader website',home:'Dashboard',overdue:'Overdue',stock:'Book inventory',history:'Work history',account:'My account',reserved:'Active reservations',issued:'Issued books',returned:'Returned books',late:'days overdue',due:'Due date',remind:'Send reminder',condition:'Book condition',chatHint:'Send a message to the librarian or administrator.',choose:'Choose a contact',search:'Search by name',send:'Send',message:'Write a message…',older:'Older messages',noMessages:'No messages yet',reset:'Reset password',resetHint:'The old password is not visible. Enter a new password and confirm with your own password.',confirmPassword:'Current administrator password',newPassword:'New password (6–72 bytes)',resetDone:'Password changed',loginHint:'Sign in with the account for this role.',wrongRole:'Access to this workspace is denied.',adminHome:'Choose a management section',adminLead:'Manage books, readers and staff.',staffLead:'Issue and return books, and help readers.',renew:'Extend by 7 days',renewUsed:'Extended',renewExpired:'Contact the librarian',reminded:'Reminder sent',usernameNew:'New username',changeLogin:'Change username',relogin:'Saved. Please sign in again.',weekly:'Weekly quests',lifetime:'Lifetime achievements',weekInfo:'New goals every Monday. Earned XP is kept.',weekly_days:'Reading days',weekly_minutes:'Reading (minutes)',weekly_books:'Different books',remaining:n=>`${n} XP to the next level`,empty:'Nothing here yet',pdfDone:'Finish reading',login:'Sign in',allHistory:'Latest 1000 records',resetConfirm:'Change password',loginChangeHint:'Username: 3–40 Latin letters, digits or underscores.'}
  };
  const tr=k=>words[state.lang]?.[k]??words.kk[k]??k;
  const h=v=>esc(v), label=k=>h(tr(k)), roleName=r=>tr(r==='ADMIN'?'admin':r==='LIBRARIAN'?'staff':'reader');
  const rootPath=location.pathname.replace(/\/$/,'')||'/';
  const initialPage=rootPath==='/admin'?'admin':rootPath==='/librarian'?'staff':rootPath==='/contact'?'contact':null;
  let staffTab='dashboard',adminRun=0,staffRun=0,chat=null,pendingPeer=0,unread=0,gateRole='admin',booted=false,passportData=null;
  const baseAdmin=renderAdmin,baseCurrent=renderCurrent,baseHeader=updateHeader,baseBooks=renderMyBooks,baseAccount=renderAccount,baseApi=api;
  function el(tag,cls,html){const node=document.createElement(tag);if(cls)node.className=cls;if(html!=null)node.innerHTML=html;return node}
  function day(){const parts=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Almaty',year:'numeric',month:'2-digit',day:'2-digit'}).formatToParts(new Date());const v=Object.fromEntries(parts.map(p=>[p.type,p.value]));return `${v.year}-${v.month}-${v.day}`}
  function daysLate(d){return Math.max(0,Math.round((Date.parse(day()+'T00:00:00Z')-Date.parse(String(d).slice(0,10)+'T00:00:00Z'))/86400000))||0}
  function dateLabel(d){return d?h(localDate(String(d).slice(0,10))):'—'}
  function stamp(d){return h(String(d||'').replace('T',' ').slice(0,16))}
  function closeChat(){chat=null}
  function pathFor(page){return page==='admin'?'/admin':page==='staff'?'/librarian':page==='contact'?'/contact':page==='portal-gate'?(gateRole==='admin'?'/admin':'/librarian'):page==='home'?'/':'/#'+page}
  function activate(page,{historyMode='push'}={}){
    if(state.page!==page)closeChat();
    const mode=page==='admin'?'admin':page==='staff'?'staff':page==='portal-gate'?gateRole:'';
    document.body.dataset.portal=mode;
    document.body.classList.toggle('portal-gated',page==='portal-gate');
    state.page=page;document.querySelectorAll('.page').forEach(x=>x.classList.toggle('is-active',x.id==='page-'+page));
    renderCurrent();updateHeader();
    const url=pathFor(page);if(historyMode!=='none'&&location.pathname+location.hash!==url)history[historyMode==='replace'?'replaceState':'pushState'](null,'',url);
    window.scrollTo({top:0,behavior:'instant'});
  }
  go=function(page){
    if(page==='admin'||page==='staff'){
      if(!isLogged()){gateRole=page;activate('portal-gate');return}
      if((page==='admin'&&!isAdmin())||(page==='staff'&&!isStaff())){toast(tr('wrongRole'));return}
    }
    if(['contact','favorites','mybooks','account','passport'].includes(page)&&!isLogged()){
      if(page==='contact'){activate('contact');return}
      if(!$('auth-dialog').open)openAuth();return;
    }
    if(page==='account'&&document.body.dataset.portal&&isStaff()){
      if(document.body.dataset.portal==='admin'){state.admin='account';page='admin'}else{staffTab='account';page='staff'}
    }
    activate(page);
  };
  function updateNavBadges(){document.querySelectorAll('[data-portal-chat-label]').forEach(n=>{n.textContent=tr(n.dataset.portalChatLabel)+(unread?` (${unread})`:'')})}
  updateHeader=function(){
    baseHeader();if(!isLogged())unread=0;
    const contact=$('portal-contact-link');if(contact){contact.textContent=tr('contact')+(unread?` (${unread})`:'');contact.classList.toggle('active',state.page==='contact')}
    const portalBrand=$('portal-brand');if(portalBrand){portalBrand.textContent=document.body.dataset.portal==='admin'?'ParaQ ADMIN':'ParaQ STAFF'}
    const menu=$('portal-top-actions');if(menu)menu.innerHTML=`<button class="secondary-btn" data-nav="home">${label('publicSite')}</button><button class="secondary-btn" data-action="logout" ${!isLogged()?'hidden':''}>${h(t('logout'))}</button>`;
    updateNavBadges();
  };
  function initLayout(){
    const nav=document.querySelector('.desktop-nav');const contact=el('button','',label('contact'));contact.id='portal-contact-link';contact.dataset.nav='contact';nav.append(contact);
    const mobile=document.querySelector('.mobile-nav');const cm=el('button','portal-mobile-contact',`<span aria-hidden="true">✉</span><small data-portal-chat-label="contact">${label('contact')}</small>`);cm.dataset.nav='contact';mobile.append(cm);
    const logo=el('div','portal-brand','ParaQ ADMIN');logo.id='portal-brand';document.querySelector('.head-inner').prepend(logo);
    const actions=el('div','portal-top-actions');actions.id='portal-top-actions';document.querySelector('.head-inner').append(actions);
    const contactPage=el('section','page',`<div class="section-top"><div><span class="eyebrow">PARAQ SUPPORT</span><h1 id="portal-contact-title"></h1><p id="portal-contact-hint" class="muted"></p></div></div><div id="portal-public-chat"></div>`);contactPage.id='page-contact';$('app').append(contactPage);
    const gate=el('section','page portal-gate');gate.id='page-portal-gate';$('app').append(gate);
    const adminSide=$('admin-side');adminSide.querySelector('[data-admin="reports"]')?.remove();
    for(const [key,icon] of [['chat','✉'],['account','⚙']]){const b=el('button','',icon+' '+label(key));b.dataset.admin=key;if(key==='chat')b.dataset.portalChatLabel='chat';adminSide.append(b)}
    adminSide.prepend(el('div','portal-side-brand','<b>PARAQ</b><small>ADMIN CONSOLE</small>'));
    adminSide.append(el('div','portal-side-bottom',`<button data-nav="home">${label('publicSite')}</button><button data-action="logout">${h(t('logout'))}</button>`));
    const page=$('page-staff'),forms=page.querySelector('.staff-top'),tablePanel=$('staff-reservations').parentElement;
    const layout=el('div','admin-layout portal-staff-layout');layout.innerHTML='<aside id="portal-staff-nav" class="admin-side"></aside><div id="portal-staff-main" class="admin-main"><div id="portal-staff-extra"></div></div>';
    page.append(layout);$('portal-staff-main').append(forms,tablePanel);tablePanel.id='portal-staff-table';forms.id='portal-staff-forms';
    const reset=el('dialog','modal portal-reset');reset.id='portal-reset';document.body.append(reset);
    const accountSide=document.querySelector('.account-side');if(accountSide){const box=el('div','panel portal-account-contact',`<button class="secondary-btn" data-nav="contact" data-portal-chat-label="contact">${label('contact')}</button>`);accountSide.append(box)}
  }
  function renderGate(){
    const role=gateRole==='admin'?'admin':'staff';const g=$('page-portal-gate');
    g.innerHTML=`<div class="portal-login-layout"><div class="portal-login-hero"><span class="eyebrow">PARAQ / ${role==='admin'?'ADMIN':'STAFF'}</span><h1>${label(role)}</h1><p>${label(role==='admin'?'adminLead':'staffLead')}</p></div><div class="panel portal-login-card"><h2>${label('login')}</h2><p class="muted">${label('loginHint')}</p><form id="portal-login-form" class="form-stack"><label><span>${h(t('username'))}</span><input name="username" autocomplete="username" required></label><label><span>${h(t('password'))}</span><input name="password" type="password" autocomplete="current-password" required></label><button class="primary-btn" type="submit">${label('login')}</button></form><button class="link-btn" data-nav="home">${label('publicSite')}</button></div></div>`;
  }
  function quick(key,name,description,attr='data-admin'){return `<button class="portal-quick" ${attr}="${key}"><strong>${h(name)}</strong><span>${h(description||'')}</span><b aria-hidden="true">→</b></button>`}
  function accountView(root){
    root.innerHTML=`<div class="portal-account-grid"><div class="panel"><h3>${label('account')}</h3><p><b>${h(state.user?.full_name)}</b><br><span class="muted">${h(state.user?.username)} · ${h(roleName(state.user?.role))}</span></p><form class="form-stack" data-portal-form="username"><label><span>${label('usernameNew')}</span><input name="username" autocomplete="username" minlength="3" maxlength="40" pattern="[A-Za-z0-9_]+" required></label><p class="mini muted">${label('loginChangeHint')}</p><label><span>${h(t('oldPassword'))}</span><input type="password" name="currentPassword" autocomplete="current-password" required></label><button class="primary-btn">${label('changeLogin')}</button></form></div><div class="panel"><h3>${h(t('security'))}</h3><form class="form-stack" data-portal-form="password"><label><span>${h(t('oldPassword'))}</span><input type="password" name="oldPassword" autocomplete="current-password" required></label><label><span>${label('newPassword')}</span><input type="password" name="newPassword" autocomplete="new-password" minlength="6" maxlength="72" required></label><button class="primary-btn">${h(t('changePassword'))}</button></form></div></div>`;
  }
  renderAdmin=async function(){
    if(!isAdmin())return;
    const run=++adminRun,section=state.admin;if(section==='reports'){state.admin='dashboard';return renderAdmin()}
    const side=$('admin-side');side.querySelectorAll('[data-admin]').forEach(b=>b.classList.toggle('selected',b.dataset.admin===section));
    const bottom=side.querySelector('.portal-side-bottom');if(bottom){bottom.querySelector('[data-nav]').textContent=tr('publicSite');bottom.querySelector('[data-action]').textContent=t('logout')}
    const dashboard=side.querySelector('[data-admin="dashboard"]');if(dashboard)dashboard.textContent=tr('home');
    side.querySelector('[data-admin="account"]').textContent=tr('account');updateNavBadges();
    const heading=$('page-admin').querySelector('.section-top');heading.querySelector('h1').textContent=tr('admin');heading.querySelector('p').textContent=tr('adminLead');
    const root=$('admin-content');
    if(section!=='chat')closeChat();
    if(section==='dashboard'){
      root.innerHTML=`<div class="portal-welcome"><span class="eyebrow">ADMIN / PARAQ</span><h2>${label('adminHome')}</h2><p>${label('adminLead')}</p></div><div class="portal-quick-grid">${quick('books',t('manageBooks'))}${quick('users',t('manageUsers'))}${quick('staff',t('manageStaff'))}${quick('chat',tr('chat'))}${quick('logs',t('logs'))}${quick('account',tr('account'))}</div>`;return;
    }
    if(section==='chat'){mountChat(root);return}
    if(section==='account'){accountView(root);return}
    await baseAdmin();
    if(run!==adminRun){if(state.page==='admin'&&state.admin!==section)renderAdmin();return}
    if(['users','staff'].includes(section))root.querySelectorAll(`[data-action="${section==='users'?'user-ban':'staff-ban'}"]`).forEach(b=>{const reset=el('button','small-btn portal-reset-button',label('reset'));reset.type='button';reset.dataset.portalReset=b.dataset.id;b.parentElement.append(reset)});
  };
  const staffSections=()=>[['dashboard','⌂',tr('home')],['reservations','▤',t('reservations')],['issue','↗',t('issue')],['return','↩',t('returnBook')],['overdue','!',tr('overdue')],['stock','▥',tr('stock')],['history','◷',tr('history')],['chat','✉',tr('chat')],['account','⚙',tr('account')]];
  function staffNav(){const side=$('portal-staff-nav');side.innerHTML='<div class="portal-side-brand"><b>PARAQ</b><small>STAFF DESK</small></div>'+staffSections().map(([key,icon,name])=>`<button data-portal-staff="${key}" ${key==='chat'?'data-portal-chat-label="chat"':''} class="${key===staffTab?'selected':''}"><span aria-hidden="true">${icon}</span> ${h(name)}</button>`).join('')+`<div class="portal-side-bottom"><button data-nav="home">${label('publicSite')}</button><button data-action="logout">${h(t('logout'))}</button></div>`;updateNavBadges()}
  function reservationRows(rows,view){
    return table([t('reservationId'),t('name'),t('users'),t('status'),t('pickupDay'),tr('due'),view==='history'?tr('condition'):t('apply')],rows.map(r=>{
      const late=r.status==='ISSUED'?daysLate(r.due_day):0;let action='—';
      if(view==='history'){action=r.return_condition?h(t(String(r.return_condition).toLowerCase())):'—'}
      else if(['RESERVED','READY'].includes(r.status)){action=`<button class="small-btn" data-portal-fill="issue" data-rid="${Number(r.id)}">${h(t('issue'))}</button>`}
      else if(r.status==='ISSUED'){action=`<button class="small-btn" data-portal-fill="return" data-rid="${Number(r.id)}">${h(t('returnBook'))}</button>${view==='overdue'?`<button class="small-btn" data-portal-remind="${Number(r.id)}">${label('remind')}</button><button class="small-btn" data-portal-peer="${Number(r.user_id)}">${label('chat')}</button>`:''}`}
      return `<tr><td>#${Number(r.id)}</td><td><b>${h(r.title)}</b></td><td>${h(r.full_name)}<small class="muted portal-phone">${h(r.phone||'')}</small></td><td><span class="pill ${late?'portal-late':''}">${h(statusLabel(r.status))}</span>${late?`<small class="portal-late-text">${late} ${label('late')}</small>`:''}</td><td>${dateLabel(r.pickup_day)}</td><td>${dateLabel(r.due_day)}${r.renewed?`<small class="muted portal-phone">${label('renewUsed')}</small>`:''}</td><td>${action}</td></tr>`;
    }));
  }
  renderStaff=async function(){
    if(!isStaff())return;const run=++staffRun,view=staffTab;
    staffNav();const heading=$('page-staff').querySelector('.section-top');heading.querySelector('h1').textContent=tr('staff');heading.querySelector('p').textContent=tr('staffLead');
    const extra=$('portal-staff-extra'),forms=$('portal-staff-forms'),panel=$('portal-staff-table');forms.hidden=!['issue','return'].includes(view);$('issue-form').hidden=view!=='issue';$('return-form').hidden=view!=='return';panel.hidden=!['reservations','issue','return','overdue','history'].includes(view);
    if(view!=='chat')closeChat();
    if(view==='chat'){mountChat(extra);return}
    if(view==='account'){accountView(extra);return}
    extra.innerHTML='';
    if(view==='stock'){
      extra.innerHTML=`<div class="portal-view-head"><h2>${label('stock')}</h2></div>`+table([t('name'),t('author'),t('copies'),t('available')],state.books.filter(b=>Number(b.copies)>0).map(b=>`<tr><td>${h(title(b))}</td><td>${h(b.author)}</td><td>${Number(b.copies)}</td><td>${Number(b.available)}</td></tr>`));return;
    }
    try{
      if(view==='dashboard'){
        extra.innerHTML=`<div class="panel">${h(t('loading'))}</div>`;
        const s=await api('/api/staff/portal/summary');if(run!==staffRun||state.page!=='staff')return;
        extra.innerHTML=`<div class="portal-welcome"><span class="eyebrow">STAFF / PARAQ</span><h2>${label('home')}</h2><p>${label('staffLead')}</p></div><div class="portal-stat-grid">${[['reserved','reservations'],['issued','return'],['overdue','overdue'],['returned','history']].map(([k,v])=>`<button data-portal-staff="${v}" class="portal-stat ${k==='overdue'?'portal-stat-warn':''}"><span>${label(k)}</span><strong>${Number(s[k])}</strong></button>`).join('')}</div><div class="portal-quick-grid">${quick('issue',t('issue'),'','data-portal-staff')}${quick('return',t('returnBook'),'','data-portal-staff')}${quick('chat',tr('chat'),'','data-portal-staff')}${quick('stock',tr('stock'),'','data-portal-staff')}</div>`;return;
      }
      panel.querySelector('h3').textContent=staffSections().find(x=>x[0]===view)?.[2]||tr('history');
      $('staff-reservations').innerHTML=`<p>${h(t('loading'))}</p>`;
      const rows=await api('/api/staff/portal/reservations?view='+encodeURIComponent(view));if(run!==staffRun||state.page!=='staff')return;
      $('staff-reservations').innerHTML=reservationRows(rows,view)+(view==='history'?`<p class="muted mini">${label('allHistory')}</p>`:'');
    }catch(e){if(run===staffRun){extra.innerHTML=`<div class="panel">${h(e.message)}</div>`;toast(e.message)}}
  };
  renderMyBooks=function(){baseBooks();if(state.tab!=='physical')return;document.querySelectorAll('[data-action="renew"]').forEach(b=>{const r=state.reservations.find(x=>Number(x.id)===Number(b.dataset.id));if(r&&daysLate(r.due_day)>0){b.replaceWith(el('span','portal-late-text',label('renewExpired')))}else b.textContent=tr('renew')})};
  renderAccount=function(){baseAccount();document.querySelectorAll('[data-portal-chat-label="contact"]').forEach(x=>x.textContent=tr('contact'))};
  renderCurrent=function(){if(state.page==='contact'){renderContact();return}if(state.page==='portal-gate'){renderGate();return}baseCurrent()};
  function renderContact(){
    $('portal-contact-title').textContent=tr('contact');$('portal-contact-hint').textContent=tr('chatHint');
    if(!isLogged()){$('portal-public-chat').innerHTML=`<div class="panel"><p>${h(t('loginNeeded'))}</p><button class="primary-btn" data-action="auth">${label('login')}</button></div>`;return}
    mountChat($('portal-public-chat'));
  }
  function chatVisible(c){return chat===c&&c.root.isConnected&&((state.page==='contact'&&c.root.id==='portal-public-chat')||(state.page==='admin'&&state.admin==='chat'&&c.root.id==='admin-content')||(state.page==='staff'&&staffTab==='chat'&&c.root.id==='portal-staff-extra'))}
  function mountChat(root){
    if(chat&&chat.root===root&&chat.lang===state.lang&&chatVisible(chat)){if(pendingPeer){choosePeer(chat,pendingPeer);pendingPeer=0}return}
    const c={root,lang:state.lang,peer:pendingPeer||0,people:[],messages:[],search:'',busy:false,loadingPeople:false,loadingMessages:false,older:false,draft:''};pendingPeer=0;chat=c;
    root.innerHTML=`<div class="portal-chat"><aside class="portal-chat-people panel"><h3>${label('chat')}</h3><input type="search" class="portal-chat-search" placeholder="${label('search')}" aria-label="${label('search')}" maxlength="120"><div class="portal-chat-list"></div></aside><section class="portal-chat-room panel"><div class="portal-chat-room-head"><h3>${label('choose')}</h3></div><div class="portal-chat-messages" role="log" aria-live="polite"></div><form class="portal-chat-form" hidden><textarea name="text" rows="2" maxlength="2000" required placeholder="${label('message')}"></textarea><button class="primary-btn">${label('send')}</button></form></section></div>`;
    c.list=root.querySelector('.portal-chat-list');c.room=root.querySelector('.portal-chat-messages');c.head=root.querySelector('.portal-chat-room-head');c.form=root.querySelector('.portal-chat-form');c.searchInput=root.querySelector('.portal-chat-search');
    c.searchInput.addEventListener('input',()=>{clearTimeout(c.searchTimer);c.search=c.searchInput.value;c.searchTimer=setTimeout(()=>loadPeople(c),250)});
    c.form.addEventListener('submit',e=>sendMessage(c,e));c.list.addEventListener('click',e=>{const btn=e.target.closest('[data-chat-id]');if(btn)choosePeer(c,Number(btn.dataset.chatId))});
    loadPeople(c);if(c.peer)choosePeer(c,c.peer);
  }
  async function loadPeople(c){if(!chatVisible(c)||c.loadingPeople)return;c.loadingPeople=true;const search=c.search;
    try{const list=await api('/api/contact/people?search='+encodeURIComponent(search));if(!chatVisible(c)||search!==c.search)return;c.people=list;
      c.list.innerHTML=list.length?list.map(p=>`<button class="portal-chat-person ${Number(p.id)===c.peer?'selected':''}" data-chat-id="${Number(p.id)}"><span class="portal-avatar">${h(String(p.full_name||'?').slice(0,1).toUpperCase())}</span><span><b>${h(p.full_name)}</b><small>${h(roleName(p.role))}</small></span>${Number(p.unread)?`<em>${Number(p.unread)}</em>`:''}</button>`).join(''):`<p class="muted">${label('empty')}</p>`;
      if(c.peer){const p=list.find(x=>Number(x.id)===c.peer);if(p)c.head.querySelector('h3').textContent=p.full_name+' · '+roleName(p.role)}
    }catch(e){if(chatVisible(c))c.list.innerHTML=`<p class="portal-late-text">${h(e.message)}</p>`}finally{c.loadingPeople=false;if(chatVisible(c)&&search!==c.search)loadPeople(c)}
  }
  function choosePeer(c,id){if(!chatVisible(c)||!id)return;c.peer=id;c.messages=[];c.older=false;c.lastKey='';c.form.reset();c.form.hidden=false;c.room.innerHTML='';const person=c.people.find(x=>Number(x.id)===id);c.head.querySelector('h3').textContent=person?person.full_name+' · '+roleName(person.role):tr('chat');c.list.querySelectorAll('[data-chat-id]').forEach(b=>b.classList.toggle('selected',Number(b.dataset.chatId)===id));loadMessages(c,true)}
  function paintMessages(c,scrollBottom=false){
    const prevTop=c.room.scrollTop,prevHeight=c.room.scrollHeight;const closeToBottom=prevHeight-prevTop-c.room.clientHeight<70;
    c.room.innerHTML=(c.older?`<button class="secondary-btn portal-older">${label('older')}</button>`:'')+(c.messages.length?c.messages.map(m=>`<div class="portal-bubble ${Number(m.sender_id)===Number(state.user.id)?'mine':'theirs'}"><div>${h(m.body)}</div><small>${stamp(m.created_at)} ${Number(m.sender_id)===Number(state.user.id)&&m.read_at?'✓✓':''}</small></div>`).join(''):`<p class="muted">${label('noMessages')}</p>`);
    const b=c.room.querySelector('.portal-older');if(b)b.onclick=()=>loadOlder(c);
    if(scrollBottom||closeToBottom)c.room.scrollTop=c.room.scrollHeight;else c.room.scrollTop=prevTop;
  }
  async function loadMessages(c,initial=false){if(!chatVisible(c)||!c.peer||c.loadingMessages)return;c.loadingMessages=true;const pid=c.peer;
    try{const rows=await api(`/api/contact/${pid}/messages`);if(!chatVisible(c)||pid!==c.peer)return;
      c.form.hidden=false;const old=c.messages.filter(m=>rows.length&&Number(m.id)<Number(rows[0].id));c.messages=[...old,...rows];if(!old.length)c.older=rows.length===100;
      const key=c.messages.map(x=>x.id+':'+Boolean(x.read_at)).join(',');if(key!==c.lastKey||initial){c.lastKey=key;paintMessages(c,initial)}
      const last=c.messages.at(-1);if(last&&document.visibilityState==='visible'&&c.messages.some(m=>Number(m.sender_id)===pid&&!m.read_at)){await api(`/api/contact/${pid}/read`,{method:'POST',body:{throughId:Number(last.id)}});loadPeople(c);refreshUnread()}
    }catch(e){if(chatVisible(c)&&pid===c.peer){c.room.innerHTML=`<p class="portal-late-text">${h(e.message)}</p>`;c.form.hidden=true}}
    finally{c.loadingMessages=false;if(chatVisible(c)&&pid!==c.peer)loadMessages(c,true)}
  }
  async function loadOlder(c){if(!chatVisible(c)||!c.messages.length||c.loadingMessages)return;c.loadingMessages=true;const pid=c.peer,before=Number(c.messages[0].id);try{const rows=await api(`/api/contact/${pid}/messages?before=${before}`);if(!chatVisible(c)||pid!==c.peer)return;const oldHeight=c.room.scrollHeight;c.messages=[...rows,...c.messages];c.older=rows.length===100;c.lastKey=c.messages.map(x=>x.id+':'+Boolean(x.read_at)).join(',');paintMessages(c);c.room.scrollTop=Math.max(0,c.room.scrollHeight-oldHeight)}catch(e){toast(e.message)}finally{c.loadingMessages=false}}
  async function sendMessage(c,event){event.preventDefault();if(!chatVisible(c)||!c.peer||c.busy)return;const pid=c.peer,field=c.form.elements.text,body=field.value.trim();if(!body)return;c.busy=true;const button=c.form.querySelector('button');button.disabled=true;
    try{await api(`/api/contact/${pid}/messages`,{method:'POST',body:{text:body}});if(chatVisible(c)&&pid===c.peer){field.value='';await loadMessages(c,true);loadPeople(c)}}catch(e){toast(e.message)}finally{c.busy=false;button.disabled=false}}
  let unreadBusy=false;
  async function refreshUnread(){if(!isLogged()){unread=0;updateNavBadges();return}if(unreadBusy)return;unreadBusy=true;try{const x=await api('/api/contact/unread');unread=Number(x.unread||0);updateNavBadges();if(unread){$('unread').hidden=false}}catch(e){}finally{unreadBusy=false}}
  function openReset(uid){const dialog=$('portal-reset');dialog.innerHTML=`<div class="dialog-inner"><div class="dialog-top"><h2>${label('reset')}</h2><button class="close" type="button" data-portal-close>×</button></div><p class="muted">${label('resetHint')}</p><form class="form-stack" data-portal-form="reset" data-uid="${uid}"><label><span>${label('newPassword')}</span><input name="newPassword" type="password" autocomplete="new-password" minlength="6" maxlength="72" required></label><label><span>${label('confirmPassword')}</span><input name="adminPassword" type="password" autocomplete="current-password" required></label><button class="primary-btn">${label('resetConfirm')}</button></form></div>`;dialog.showModal()}
  document.addEventListener('click',e=>{
    const b=e.target.closest('button');if(!b)return;
    if(b.dataset.portalStaff){staffTab=b.dataset.portalStaff;renderStaff();return}
    if(b.dataset.portalReset){openReset(Number(b.dataset.portalReset));return}
    if(b.hasAttribute('data-portal-close')){$('portal-reset').close();$('portal-reset').innerHTML='';return}
    if(b.dataset.portalFill){staffTab=b.dataset.portalFill;renderStaff();const form=$(staffTab==='issue'?'issue-form':'return-form');form.elements.reservationId.value=b.dataset.rid;form.elements.reservationId.focus();return}
    if(b.dataset.portalPeer){pendingPeer=Number(b.dataset.portalPeer);staffTab='chat';renderStaff();return}
    if(b.dataset.portalRemind){b.disabled=true;api('/api/staff/portal/reminder/'+Number(b.dataset.portalRemind),{method:'POST'}).then(()=>toast(tr('reminded'))).catch(e=>toast(e.message)).finally(()=>b.disabled=false);return}
  });
  document.addEventListener('submit',async e=>{
    const f=e.target;if(f.id==='portal-login-form'){
      e.preventDefault();const btn=f.querySelector('button');btn.disabled=true;
      try{const data=new URLSearchParams(new FormData(f));await api('/api/auth/login',{method:'POST',body:data.toString(),headers:{'Content-Type':'application/x-www-form-urlencoded'}});await csrf();await loadUser();const expected=gateRole==='admin'?'ADMIN':'LIBRARIAN';if(state.user.role!==expected){await api('/api/auth/logout',{method:'POST'});state.user={role:'GUEST'};await csrf();toast(tr('wrongRole'));updateHeader();return}await refreshAll();activate(gateRole,{historyMode:'replace'});refreshUnread()}catch(err){toast(err.message)}finally{btn.disabled=false}return;
    }
    if(!f.dataset.portalForm)return;e.preventDefault();const btn=f.querySelector('button');btn.disabled=true;const body=Object.fromEntries(new FormData(f));
    try{if(f.dataset.portalForm==='reset'){await api(`/api/admin/accounts/${Number(f.dataset.uid)}/reset-password`,{method:'POST',body});f.reset();$('portal-reset').close();$('portal-reset').innerHTML='';toast(tr('resetDone'))}else{await api('/api/account/'+(f.dataset.portalForm==='username'?'username':'password'),{method:'POST',body});f.reset();toast(tr('relogin'));location.assign(document.body.dataset.portal==='admin'?'/admin':'/librarian')}}catch(err){toast(err.message)}finally{btn.disabled=false}
  });
  // Attach weekly missions to the original Passport without replacing its Time Capsule implementation.
  api=async function(url,opts){if(/^\/api\/reservations\/\d+\/renew$/.test(url))url=url.replace('/api/reservations/','/api/reader/reservations/');const result=await baseApi(url,opts);if(url==='/api/passport/status')passportData=result;return result};
  function decoratePassport(){const root=$('passport-content'),d=passportData;if(!root||!d?.weeklyQuests||root.querySelector('.portal-weekly'))return;const quests=root.querySelector('.pq-quests');if(!quests)return;
    const weekly=el('div','portal-weekly',`<h3>${label('weekly')}</h3><p class="mini muted">${h(d.weekStart)} – ${h(d.weekEnd)} · ${label('weekInfo')}</p><div class="pq-quests">${d.weeklyQuests.map(q=>`<article class="pq-quest ${q.done?'pq-done':''}"><div class="pq-quest-icon">◷</div><div class="pq-quest-copy"><strong>${label(q.key)}</strong><div class="pq-quest-progress"><span style="width:${Math.min(100,Math.round(100*q.current/q.target))}%"></span></div><small>${Number(q.current)}/${Number(q.target)} · +${Number(q.xp)} XP</small></div><span class="pq-quest-status">${q.done?'✓':'○'}</span></article>`).join('')}</div><h3 class="portal-lifetime-title">${label('lifetime')}</h3>`);quests.before(weekly);
    const total=root.querySelector('.pq-stats>div:nth-child(3)>strong');if(total)total.textContent=(Number(d.completedQuests)+Number(d.weeklyCompleted||0))+'/'+(d.quests.length+d.weeklyQuests.length);
    const level=root.querySelector('.pq-level-label');if(level)level.textContent=tr('remaining')(d.nextLevelXp-d.xp)+' · '+d.progressInLevel+'/'+d.levelSize+' XP';
  }
  new MutationObserver(decoratePassport).observe($('passport-content'),{childList:true});
  // Automatic, monotonic reader progress. The native browser PDF viewer is opaque;
  // PDF retains an explicit finish button, while TXT/EPUB use scroll automatically.
  const baseReadBook=readBook;let reading=null,readingTimer=0,scrollTimer=0;
  const oldProgress=$('reader-progress');const progressEl=document.createElement('progress');progressEl.id=oldProgress.id;progressEl.max=100;progressEl.value=0;progressEl.setAttribute('aria-label','Reading progress');oldProgress.replaceWith(progressEl);
  const oldContent=$('reader-content');oldContent.replaceWith(oldContent.cloneNode(true));
  function paintProgress(){ $('reader-progress').value=state.readerPercent;$('reader-percent').textContent=state.readerPercent+'%'; }
  function restorePosition(session){const node=$('reader-content');session.restoring=true;requestAnimationFrame(()=>{if(reading!==session)return;node.scrollTop=(node.scrollHeight-node.clientHeight)*state.readerPercent/100;requestAnimationFrame(()=>{if(reading===session)session.restoring=false})})}
  function startReading(){clearInterval(readingTimer);clearTimeout(scrollTimer);const node=$('reader-content');const s={id:Number(state.readerBook),saved:state.readerPercent,lastInput:Date.now(),opened:Date.now(),restoring:true,pdf:node.classList.contains('pdf-content'),queue:Promise.resolve()};reading=s;
    $('reader-save').hidden=!s.pdf;$('reader-save').textContent=tr('pdfDone');paintProgress();restorePosition(s);
    readingTimer=setInterval(()=>{if(reading!==s||!$('reader-dialog').open||document.hidden||!document.hasFocus()||Date.now()-s.lastInput>120000)return;if(!s.pdf&&node.scrollHeight-node.clientHeight<=1&&node.textContent.trim()&&Date.now()-s.opened>=15000){state.readerPercent=100;paintProgress()}saveProgress(15)},15000);
  }
  readBook=async function(id){await baseReadBook(id);if($('reader-dialog').open)startReading()};
  function readingInput(){if(reading)reading.lastInput=Date.now()}
  function scrollProgress(){const s=reading,node=$('reader-content');if(!s||s.pdf||s.restoring||!$('reader-dialog').open)return;readingInput();const max=node.scrollHeight-node.clientHeight;if(max<=1)return;const p=node.scrollTop>=max-1?100:Math.min(99,Math.max(0,Math.floor(node.scrollTop/max*100)));if(p<=state.readerPercent)return;state.readerPercent=p;paintProgress();clearTimeout(scrollTimer);if(p===100)saveProgress();else scrollTimer=setTimeout(()=>saveProgress(),650)}
  saveProgress=function(seconds=0){const s=reading;if(!s)return Promise.resolve();const p=state.readerPercent;if(!seconds&&p<=s.saved)return s.queue;
    s.queue=s.queue.catch(()=>{}).then(async()=>{if(!seconds&&p<=s.saved)return;const x=await api('/api/reader/activity/'+s.id,{method:'PUT',body:{percentage:p,activitySeconds:seconds},keepalive:true});s.saved=Math.max(s.saved,Number(x.percentage));if(reading===s){state.readerPercent=Math.max(state.readerPercent,s.saved);paintProgress()}const entry=state.progress.find(x=>Number(x.id)===s.id);if(entry)entry.percentage=Math.max(Number(entry.percentage),s.saved);else if(s.saved>0)state.progress.push({id:s.id,percentage:s.saved});if(state.page==='passport')window.renderPassport?.();else if(state.page==='mybooks')renderMyBooks()}).catch(err=>toast(err.message));return s.queue;
  };
  readerClose=function(){clearInterval(readingTimer);clearTimeout(scrollTimer);saveProgress();reading=null;const node=$('reader-content'),url=node.dataset.blobUrl;if(url){URL.revokeObjectURL(url);delete node.dataset.blobUrl}dialogClose('reader-dialog')};
  $('reader-content').addEventListener('scroll',scrollProgress,{passive:true});$('reader-save').onclick=()=>{if(reading?.pdf){state.readerPercent=100;paintProgress();saveProgress()}};
  for(const event of ['pointerdown','touchstart','wheel','keydown'])$('reader-dialog').addEventListener(event,readingInput,{passive:true});
  $('reader-language').onchange=async e=>{const s=reading;if(s)s.restoring=true;try{await loadReaderLanguage(e.target.value);if(s&&reading===s){s.pdf=false;$('reader-save').hidden=true;restorePosition(s)}}catch(err){if(s)s.restoring=false;toast(err.message)}};
  for(const id of ['reader-smaller','reader-larger']){const b=$(id),old=b.onclick;b.onclick=e=>{const s=reading;if(s)s.restoring=true;old?.(e);if(s)restorePosition(s)}}
  $('reader-dialog').addEventListener('cancel',e=>{e.preventDefault();readerClose()});window.addEventListener('pagehide',()=>{if(reading)saveProgress()});document.addEventListener('visibilitychange',()=>{if(document.hidden&&reading)saveProgress()});
  // Route bootstrap runs after the existing app has restored its authenticated user.
  initLayout();
  const originalAuthSubmit=$('auth-form').onsubmit;
  $('auth-form').onsubmit=async e=>{const wasContact=state.page==='contact';await originalAuthSubmit(e);if(wasContact&&isLogged()&&!isStaff())go('contact');refreshUnread()};
  const resetDialog=$('portal-reset');resetDialog.addEventListener('close',()=>{resetDialog.innerHTML=''});
  function syncRoute(){const p=location.pathname.replace(/\/$/,'')||'/';const page=p==='/admin'?'admin':p==='/librarian'?'staff':p==='/contact'?'contact':location.hash.slice(1)||'home';if(!['home','catalog','online','favorites','mybooks','account','passport','admin','staff','contact'].includes(page)){activate('home',{historyMode:'replace'});return}if((page==='admin'||page==='staff')&&!isLogged()){gateRole=page;activate('portal-gate',{historyMode:'none'});return}if((page==='admin'&&!isAdmin())||(page==='staff'&&!isStaff())){activate(isAdmin()?'admin':isStaff()?'staff':'home',{historyMode:'replace'});return}activate(page,{historyMode:'none'})}
  const bootstrap=setInterval(()=>{if(state.user===null)return;clearInterval(bootstrap);if(booted)return;booted=true;if(initialPage||['admin','staff','contact'].includes(location.hash.slice(1)))syncRoute();else if(state.page==='home'&&isStaff()&&!location.hash)activate(isAdmin()?'admin':'staff',{historyMode:'replace'});else updateHeader();refreshUnread()},80);
  window.addEventListener('popstate',()=>syncRoute());
  setInterval(()=>{if(!isLogged()||document.hidden)return;refreshUnread();const c=chat;if(c&&chatVisible(c)){loadPeople(c);loadMessages(c)}if(state.page==='passport'&&passportData?.weekEnd&&day()>passportData.weekEnd)window.renderPassport?.()},6000);
  document.addEventListener('visibilitychange',()=>{if(!document.hidden&&isLogged()){refreshUnread();if(chat&&chatVisible(chat)){loadPeople(chat);loadMessages(chat)}}});
})();
