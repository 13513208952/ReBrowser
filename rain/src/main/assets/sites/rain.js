if (/(^|\.)yuketang\.cn$/.test(location.hostname)) connectSite('rain',({css,listen,send})=>{
  css(`html.rb-focus :is(aside,.course-aside,.course-catalog,.left-menu){display:none!important}
    html.rb-focus :is(main,.right-content,.course-content){width:100%!important;margin:0!important}
    @media(max-width:949px), (max-height:660px) {
      html:has(.login-wraper),body:has(.login-wraper){height:auto!important;overflow-y:auto!important}
      .login-wraper{height:auto!important;min-height:100dvh;overflow:visible!important}
      .login-wraper .wrapper-inner{
        box-sizing:border-box;width:100%!important;height:auto!important;min-height:100dvh;
        padding:24px 12px;gap:18px;justify-content:center;align-items:center
      }
      .login-wraper .server-wrapper{width:min(100%,416px);padding-bottom:0;height:auto}
      .login-wraper .current-server-box{width:100%;box-sizing:border-box}
      .login-wraper .L_title{width:min(100%,416px);height:auto;flex-wrap:wrap;gap:8px;font-size:18px;line-height:26px}
      .login-wraper .L_title .logo{margin:0;width:28px;height:28px}
      .login-wraper .L_title .J_host_text{font-size:16px}
      .login-wraper .L_title :is(.download-entry,.language){position:static;transform:none;top:auto;right:auto}
      .login-wraper .login-box{width:min(100%,416px)!important;margin:0 auto!important;flex-shrink:0}
      .login-wraper .login-box :is(.toggle-box,.agreement-box,.tab-box,.content-box,.form-item,.input-box){
        box-sizing:border-box;max-width:100%
      }
      .login-wraper .login-box .agreement-box{width:100%;font-size:12px;padding:0 6px;justify-content:center;flex-wrap:wrap}
      .login-wraper .agreement-box :is(.agreement-link,.agreement-text){font-size:12px}
      .login-wraper .account-box .tab-box{padding-inline:16px;gap:8px;justify-content:space-between}
      .login-wraper .account-box .content-box{padding-inline:16px}
      .login-wraper .account-box input{min-width:0;max-width:100%}
      .login-wraper .tip_wechat{font-size:14px}
      .page-footer.J_login{position:static;width:100%;height:auto}
      .page-footer.J_login .footer-inner{width:auto;height:auto;display:flex;flex-wrap:wrap;justify-content:center;padding:0 12px}
      .page-footer.J_login .copyright{white-space:normal;text-align:center;height:auto;line-height:24px}
      .page-footer.J_login .copyright a{line-height:24px}
    }
    @media(max-width:760px){
      body,#app,.course-content,.main-content,main{min-width:0!important;max-width:100vw!important}
      .course-list,.course-card-list{display:grid!important;grid-template-columns:repeat(auto-fit,minmax(min(100%,285px),1fr))!important;gap:12px}
      .course-card,.lecture-content,.video-container{width:100%!important;min-width:0!important}
      main :is(video,iframe,canvas,img){max-width:100%!important;object-fit:contain}
      :is(.question,.problem-content,.exercise-content){white-space:normal;overflow-wrap:anywhere;font-size:16px;line-height:1.7}
      :is(pre,table){overflow-x:auto;max-width:96vw}
    }`);
  function key() {
    const params=new URLSearchParams(location.search);
    for(const k of [...params.keys()]) if(!/id$/i.test(k)&&!['lesson','chapter','unit','page'].includes(k))params.delete(k);
    params.sort();
    return 'rebrowser:resume:'+location.pathname+'?'+params+location.hash;
  }
  const clips=new WeakMap();
  function save(v){
    const id=clips.get(v);
    if(!id)return;
    if(v.ended)localStorage.removeItem(id);
    else if(v.currentTime>0)localStorage.setItem(id,String(v.currentTime));
  }
  document.addEventListener('playing',e=>{if(e.target instanceof HTMLVideoElement)clips.set(e.target,key());},true);
  for(const event of ['pause','ended'])document.addEventListener(event,e=>save(e.target),true);
  addEventListener('pagehide',()=>document.querySelectorAll('video').forEach(save));
  listen(({op})=>{
    if(op==='focus'||op==='normal') document.documentElement.classList.toggle('rb-focus',op==='focus');
    if(op==='resume'&&!document.hidden){
      const v=[...document.querySelectorAll('video')].find(x=>x.getClientRects().length);
      if(!v){send({type:'empty'});return;}
      const id=key(), saved=Number(localStorage.getItem(id));
      const seek=()=>{if(key()===id&&saved>0&&saved<v.duration)v.currentTime=saved;};
      if(v.readyState)seek();else v.addEventListener('loadedmetadata',seek,{once:true});
      v.play().catch(()=>send({type:'tap'}));
    }
    if(op==='selection')send({type:'selection',text:String(window.getSelection()).slice(0,4000)});
  });
  send({type:'ready'});
});
