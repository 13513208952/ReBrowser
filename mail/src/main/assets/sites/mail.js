if (['outlook.live.com','outlook.office.com'].includes(location.hostname)) connectSite('mail',({css,listen,send})=>{
  css(`@media(max-width:720px){
    [role=main] {min-width:0!important;max-width:100vw}
    [role=document] {line-height:1.62;overflow-wrap:anywhere;overflow-x:auto}
    [role=document] img {max-width:100%;height:auto}
    [role=listbox] [role=option] {min-height:64px}
  }`);
  listen(({op})=>{
    if(op!=='read')return;
    const visible = [...document.querySelectorAll('[role=main] [role=document], [data-app-section=MailReadCompose] [aria-label*=正文]')].filter(n=>n.getClientRects().length && !n.isContentEditable);
    const body=visible[visible.length-1];
    const title=document.querySelector('[role=main] [role=heading], [role=main] h1')?.innerText || document.title;
    const text=body?.innerText||'';
    send({type:'body',title:title.slice(0,240),text:text.slice(0,80000),truncated:text.length>80000});
  });
});
