// Turns a bright page dark. It reads the colours of the page and turns only their brightness round: pictures stay as they are, and nothing runs while the page rests.
// Not with a filter: a filter around pictures that have one themselves keeps the engine drawing without end.
const DARK_RULES = '[data-yiu-b]{background-color:var(--yiu-b)!important}[data-yiu-g]{background-image:none!important}[data-yiu-c]{color:var(--yiu-c)!important;-webkit-text-fill-color:var(--yiu-c)!important;caret-color:var(--yiu-c)!important}[data-yiu-l]{border-color:var(--yiu-l)!important}[data-yiu-f]{fill:var(--yiu-f)!important}html{color-scheme:dark!important}'

/** [r, g, b, a] of a computed colour, or null if it cannot be read or not be seen. */
function parts(text) { const n = /^rgba?\(/.test(text) ? text.match(/[\d.]+/g).map(Number) : null; return !n || n[3] === 0 ? null : [n[0], n[1], n[2], n[3] === undefined ? 1 : n[3]] }
const glow = c => (c[0] * .3 + c[1] * .59 + c[2] * .11) / 255
/** The same colour with the brightness [to] (0 to 1). Strong colours lose a little, so that they do not shout in the dark. */
function shade(c, to) {
  const r = c[0] / 255, g = c[1] / 255, b = c[2] / 255, max = Math.max(r, g, b), min = Math.min(r, g, b), d = max - min, l = (max + min) / 2; let h = 0
  if (d) h = max === r ? (g - b) / d + (g < b ? 6 : 0) : max === g ? (b - r) / d + 2 : (r - g) / d + 4
  const s = d ? d / (1 - Math.abs(2 * l - 1)) * Math.min(1, d * 3 + .1) * .85 : 0
  return `hsla(${Math.round(h * 60)},${Math.round(s * 100)}%,${Math.round(to * 100)}%,${c[3]})`
}
const under = c => glow(c) > .4 ? shade(c, .08 + (1 - glow(c)) * .33) : null
const ink = c => glow(c) < .56 ? shade(c, Math.max(c[0], c[1], c[2]) - Math.min(c[0], c[1], c[2]) > 90 ? .77 : .92 - glow(c) * .4) : null
const edge = c => glow(c) > .35 ? shade(c, .2 + (1 - glow(c)) * .25) : null

function darken(root) {
  const SKIP = new Set(['SCRIPT', 'STYLE', 'LINK', 'META', 'HEAD', 'TITLE', 'NOSCRIPT', 'TEMPLATE', 'BR', 'IMG', 'VIDEO', 'CANVAS', 'PICTURE', 'SOURCE', 'IFRAME'])
  const todo = [], set = new Set(); let busy = false
  const marks = ['b', 'g', 'c', 'l', 'f'], clean = e => { for (const m of marks) if (e.hasAttribute('data-yiu-' + m)) e.removeAttribute('data-yiu-' + m) }
  function plan(e) {
    const s = getComputedStyle(e), out = {}, back = parts(s.backgroundColor), text = parts(s.color); let b = back && under(back)
    if (s.backgroundImage.includes('gradient(') && !s.backgroundImage.includes('url(')) { const c = parts((s.backgroundImage.match(/rgba?\([^)]*\)/) || [''])[0]); const d = c && under(c); if (d) { b = d; out.g = '1' } }
    if (b) out.b = b
    if (text) { const t = ink(text); if (t) out.c = t }
    if (parseFloat(s.borderTopWidth) || parseFloat(s.borderBottomWidth) || parseFloat(s.borderLeftWidth) || parseFloat(s.borderRightWidth)) { const c = parts(s.borderBottomWidth === '0px' ? s.borderTopColor : s.borderBottomColor), l = c && edge(c); if (l) out.l = l }
    if (e.namespaceURI === 'http://www.w3.org/2000/svg' && e.tagName !== 'svg') { const c = parts(s.fill); if (c && glow(c) < .25) out.f = ink(c) }
    return out
  }
  // First all is read, then all is written, some hundred parts at a time. So the page stays quick to the finger.
  function step() {
    const some = todo.splice(0, 150).filter(e => { set.delete(e); return e.isConnected }); for (const e of some) clean(e); const plans = some.map(plan)
    some.forEach((e, i) => { const p = plans[i]; for (const k in p) { e.setAttribute('data-yiu-' + k, ''); if (k !== 'g') e.style.setProperty('--yiu-' + k, p[k]) } })
    watch.takeRecords(); if (todo.length) setTimeout(step, 0); else busy = false
  }
  function add(e) { if (e.nodeType !== 1 || SKIP.has(e.tagName) || set.has(e)) return; set.add(e); todo.push(e) }
  function all(e) { add(e); if (e.nodeType === 1) for (const x of e.getElementsByTagName('*')) add(x); if (!busy && todo.length) { busy = true; setTimeout(step, 0) } }
  const watch = new MutationObserver(list => { for (const m of list) { if (m.type === 'childList') m.addedNodes.forEach(all); else all(m.target) } })
  // What has no colour of its own lies on white, so the page itself gets the dark ground.
  if (!parts(getComputedStyle(root).backgroundColor)) { root.style.setProperty('--yiu-b', '#121317'); root.setAttribute('data-yiu-b', '') }
  const own = root.hasAttribute('data-yiu-b'); all(document.body || root); if (!own) { all(root) } else { const c = ink(parts(getComputedStyle(root).color) || [0, 0, 0, 1]); if (c) { root.style.setProperty('--yiu-c', c); root.setAttribute('data-yiu-c', '') } }
  watch.observe(document.body || root, { childList: true, subtree: true, attributes: true, attributeFilter: ['class', 'style', 'hidden', 'open', 'aria-expanded'] })
}
