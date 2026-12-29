// Runs in each page. It hides what is left of ads, says no to cookies, and looks if there is something to read.
if (window === window.top) (async () => {
  const seen = new Set(), tell = m => browser.runtime.sendNativeMessage('browser', m).catch(() => { }), wait = ms => new Promise(r => setTimeout(r, ms))
  const plan = await browser.runtime.sendMessage({ t: 'hello' }).catch(() => null); if (!plan) return
  tell({ t: 'tab', tab: plan.tab })
  function names() {
    const out = [], all = document.querySelectorAll('[class],[id]'), most = Math.min(all.length, 6000), add = n => { if (!seen.has(n)) { seen.add(n); out.push(n) } }
    for (let i = 0; i < most; i++) { const e = all[i]; if (typeof e.id === 'string' && e.id) add('#' + e.id); for (const c of e.classList) add('.' + c) }
    return out
  }
  let answered = false
  function look() {
    if (plan.names) { const some = names(); if (some.length) browser.runtime.sendMessage({ t: 'names', names: some }).catch(() => { }) }
    if (plan.asks && !answered && sayNo(plan.still) === 'no') { answered = true; tell({ t: 'answered' }) }
  }
  function read() { tell({ t: 'readable', on: location.pathname.length > 1 && isProbablyReaderable(document), long: location.pathname.length > 12 }) }
  const after = (name, when) => document.readyState === 'complete' || when.includes(document.readyState) ? Promise.resolve() : new Promise(r => window.addEventListener(name, r, { once: true, capture: true }))
  await after('DOMContentLoaded', ['interactive']); look(); read()
  await wait(700); look(); await wait(1100); look(); read()
  await after('load', []); await wait(300); read(); await wait(2200); look(); await wait(4000); look()
})()
