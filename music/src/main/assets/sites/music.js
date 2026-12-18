// This document is a service adapter. Do not attach player controls, capture credentials or start web audio.
if (location.origin === 'https://music.163.com' && location.pathname === '/st/webplayer') {
  connectSite('music', async ({listen, send, trace}) => {
    const page = window.wrappedJSObject;
    const args = object => cloneInto(object, page);
    async function client() {
      if (document.readyState === 'loading') await new Promise(done => document.addEventListener('DOMContentLoaded', done, {once:true}));
      const chunks = page.webpackJsonp;
      if (!Array.isArray(chunks)) return;
      // Inspect completed exports only. Requiring a missing module can poison the site's own cache.
      let cache;
      const key = 'remusic_' + crypto.randomUUID();
      const getCache = (_, __, loader) => { cache = (loader.wrappedJSObject || loader).c; };
      const registration = cloneInto([[], {[key]:getCache}, [[key]]], page, {cloneFunctions:true});
      try { chunks.push(registration); }
      finally {
        const slot = chunks.indexOf(registration);
        if (slot >= 0) chunks.splice(slot, 1);
        if (cache) delete cache[key];
      }
      for (let i = 0; i < 100; i++) {
        if (cache?.[15]?.l) return cache[15].exports;
        await new Promise(done => setTimeout(done, 100));
      }
    }
    let api;
    try { api = await client(); } catch { trace('SCRIPT_ERROR'); }
    if (typeof api?.Ah !== 'function') {
      trace('SOURCE_UNAVAILABLE'); send({type:'failure'}); return;
    }
    const image = url => String(url || '').replace(/^http:/, 'https:').split('?')[0].slice(0, 512);
    function track(s) {
      const artists = Array.from(s.ar || s.artists || [], a => String(a.name || '')).filter(Boolean);
      return {id:String(s.id), title:String(s.name || '').slice(0, 256), artist:artists.join(' / ').slice(0, 256) || '网易云音乐',
        ms:Number(s.dt || s.duration || 0), album:String((s.al || s.album)?.name || '').slice(0, 256),
        art:image((s.al || s.album)?.picUrl)};
    }
    const playlists = new Map();
    async function list(id, offset, limit, uid) {
      if (!offset || !playlists.has(id)) {
        const {playlist} = await api.bh(args({id, n:0, s:0, newStyle:true}));
        if (!Array.isArray(playlist.trackIds) || playlist.trackIds.length < playlist.trackCount) throw Error();
        playlists.set(id, Array.from(playlist.trackIds, t => String(t.id)));
      }
      const order = playlists.get(id);
      const ids = order.slice(offset, offset + limit);
      const data = ids.length ? await api.Yg(args({c:JSON.stringify(ids.map(id => ({id})))}), args({formatOption:{uid}})) : [];
      const byId = new Map(Array.from(data.songs || data, s => [String(s.id), s]));
      const songs = ids.map(id => track(byId.get(id) || {id,name:'暂不可用'}));
      return {songs, next:offset + ids.length < order.length ? offset + ids.length : 0};
    }
    async function run(op, value, uid, quality) {
      if (op === 'push') {
        const {likes, name, ids} = JSON.parse(value);
        if (!ids.length || !ids.every(id => /^[1-9]\d*$/.test(id))) throw Error();
        if (likes) {
          for (const trackId of ids) {
            const r = await api.Qf(args({trackId,userid:uid,like:true}));
            if (r.code !== 200) throw Error();
          }
        } else {
          const created = await api.re(args({uid,name,privacy:10}));
          if (created.code !== 200 || !created.id) throw Error();
          const r = await api.Kg(args({op:'add',pid:String(created.id),trackIds:JSON.stringify(ids)}));
          if (r.code !== 200) throw Error();
        }
        return {ok:true};
      }
      if (op === 'discover') {
        const [shelves, daily] = await Promise.all([api.rg(args({uid, offset:0, limit:1000})),
          api.nc(args({}), args({formatOption:{uid}})).catch(() => null)]);
        if (!Array.isArray(shelves.playlist)) throw Error();
        const lists = Array.from(shelves.playlist, p => ({id:String(p.id), title:String(p.name).slice(0,128), art:image(p.coverImgUrl),
          likes:Number(p.specialType) === 5 && String(p.userId) === uid}));
        return {lists, songs:Array.from(daily?.recommend || [], track).slice(0, 100)};
      }
      if (op === 'search') {
        const result = await api.tf(args({keyword:value, scene:'NORMAL', needCorrect:true, offset:0, limit:50}), args({formatOption:{uid}}));
        if (!Array.isArray(result.list)) throw Error();
        return {songs:Array.from(result.list, track)};
      }
      if (op === 'playlist' && /^\d+:\d+$/.test(value)) {
        const [id, start] = value.split(':');
        return list(id, Number(start), 200, uid);
      }
      if (!/^[1-9]\d*$/.test(value)) throw Error();
      if (op === 'lyrics') {
        const lyrics = await api.Rf(args({id:value, lv:-1, tv:-1, rv:-1, yv:-1}));
        return {lyrics:String(lyrics.lrc?.lyric || '').slice(0, 160000),
          translation:String(lyrics.tlyric?.lyric || '').slice(0, 160000)};
      }
      if (op !== 'stream' && op !== 'download') throw Error();
      const levels = ['lossless','exhigh','higher','standard'];
      for (const level of levels.slice(Math.max(0, levels.indexOf(quality)))) {
        const encodeType = level === 'lossless' ? 'flac' : 'mp3';
        let result;
        try {
          result = op === 'stream'
            ? await api.Of(args({ids:[value], level, encodeType, trialMode:-1}))
            : await api.Mf(args({id:value, level, encodeType}));
        } catch (error) {
          if (error?.body?.code === 404) continue;
          throw error;
        }
        const item = op === 'stream' ? result.data?.[0] : result.data;
        if (!item?.url || item.code !== 200 || String(item.id) !== value || item.freeTrialInfo) continue;
        // The download reader detects NCM by signature. The streaming player only accepts plain audio.
        if (op === 'stream' && item.encryptType && item.encryptType !== 'none') continue;
        return {url:String(item.url).replace(/^http:/, 'https:'),level:item.level || level};
      }
      return {error:'rights'};
    }
    listen(async ({op, value, request, quality}) => {
      let data;
      try {
        const account = await api.Ah(args({}));
        const uid = String(account?.profile?.userId || '');
        if (!/^[1-9]\d*$/.test(uid)) { trace('ACCOUNT_ABSENT'); data = {error:'login'}; }
        else data = await run(op, value, uid, quality);
      } catch { trace('COMMAND_ERROR'); data = {error:'service'}; }
      send({type:'result', request, ...data});
    });
    trace('SOURCE_READY');
    send({type:'available'});
  });
}
