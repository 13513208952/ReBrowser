// Each document gets only its own site's fixed event channel. No native JavaScript evaluator.
async function connectSite(name, start) {
  if (window !== top || location.protocol !== 'https:') return;
  let actual;
  try { actual = await browser.runtime.sendNativeMessage('layout',{type:'identify'}); }
  catch { return; } // No delegate in ordinary browser tabs.
  if (actual !== name) return;
  const port = browser.runtime.connectNative('layout');
  const send = value => port.postMessage(value);
  const trace = code => send({type:'diagnostic',code});
  const listen = fn => port.onMessage.addListener(async message => {
    try { await fn(message); }
    catch (error) { trace('COMMAND_ERROR'); throw error; }
  });
  const css = rules => {
    const style = document.createElement('style');
    style.textContent = rules;
    document.documentElement.append(style);
    return style;
  };
  if (!document.documentElement) await new Promise(resolve => document.addEventListener('DOMContentLoaded',resolve,{once:true}));
  trace('SCRIPT_START');
  try { await start({send,listen,css,trace}); }
  catch (error) { trace('SCRIPT_ERROR'); throw error; }
  trace('SCRIPT_READY');
}
