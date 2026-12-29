// The lists lie in the app. Every request is asked there, over one line that stays open.
const line = browser.runtime.connectNative('browser'), waiting = new Map(); let count = 0

function ask(what) {
  return new Promise(done => {
    const n = ++count; waiting.set(n, done); line.postMessage(Object.assign({ n }, what))
    setTimeout(() => { if (waiting.delete(n)) done({}) }, 4000)
  })
}

line.onMessage.addListener(async m => {
  if (!m.what) { const done = waiting.get(m.n); if (waiting.delete(m.n)) done(m); return }
  let got = null; try { got = await jobs[m.what](m.tab) } catch (e) { }
  line.postMessage({ t: 'got', n: m.n, got })
})

const jobs = {
  read: async tab => { await browser.tabs.executeScript(tab, { file: 'Readability.js' }); return (await browser.tabs.executeScript(tab, { file: 'article.js' }))[0] },
  save: async tab => (await browser.tabs.executeScript(tab, { file: 'save.js' }))[0]
}

browser.webRequest.onBeforeRequest.addListener(d => {
  const tab = d.tabId, hidden = !!d.incognito
  if (d.type === 'main_frame') { line.postMessage({ t: 'new', tab, link: d.url, hidden }); return }
  if ((d.originUrl || '').startsWith('moz-extension:')) return
  const above = d.frameAncestors, top = above && above.length ? above[above.length - 1].url : d.documentUrl || d.originUrl || ''
  if (!top.startsWith('http')) return
  return ask({ t: 'ask', tab, link: d.url, top, type: d.type, hidden }).then(a => a.no ? { cancel: true } : {})
}, { urls: ['http://*/*', 'https://*/*', 'ws://*/*', 'wss://*/*'] }, ['blocking'])

browser.runtime.onMessage.addListener(async (m, from) => {
  if (m.t === 'dim') { browser.tabs.insertCSS(from.tab.id, { code: m.css, cssOrigin: 'user', runAt: 'document_start' }).catch(() => { }); return }
  const tab = from.tab.id, first = m.t === 'hello'
  const a = await ask({ t: 'hide', first, names: m.names || [], top: from.url, hidden: from.tab.incognito })
  if (a.css) browser.tabs.insertCSS(tab, { code: a.css, cssOrigin: 'user', runAt: 'document_start' }).catch(() => { })
  return { tab, names: !!a.names, asks: !!a.asks, still: !!a.still, dim: !!a.dim }
})

line.postMessage({ t: 'ready' })
