if (location.hostname==='chatgpt.com') connectSite('chat',({css,listen,send})=>{
  css(`@media(max-width:760px){
    main, main article {min-width:0!important; max-width:100vw}
    main article .markdown {overflow-wrap:anywhere;line-height:1.68}
    main article :is(pre,table){max-width:calc(100vw - 44px);overflow-x:auto;display:block}
    main article [data-message-author-role=user] img {max-height:32dvh;object-fit:contain}
    #prompt-textarea {font-size:16px;max-height:35dvh;overflow-y:auto}
    main form {padding-bottom:env(safe-area-inset-bottom)}
    main [data-testid=conversation-turn-actions]{flex-wrap:wrap}
  }`);
  let questions = [];
  listen(({op})=>{
    if (op==='outline') {
      questions = [...document.querySelectorAll('main [data-message-author-role="user"]')].slice(-32).reverse();
      send({type:'outline', items:questions.map(n=>n.innerText.trim().slice(0,120))});
      return;
    }
    if (/^jump:\d+$/.test(op)) {
      questions[Number(op.slice(5))]?.scrollIntoView({block:'center',behavior:'smooth'});
      questions=[];
      return;
    }
    const items = document.querySelectorAll('main article');
    if (op==='top') items[0]?.scrollIntoView({block:'start'});
    if (op==='end') items[items.length-1]?.scrollIntoView({block:'end'});
    if (op==='attach') {
      const trigger=document.querySelector('button[data-testid=composer-plus-btn],#composer-plus-btn');
      if(trigger) trigger.click(); else send({type:'manual'});
    }
  });
});
