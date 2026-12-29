// Makes one file of this page: pictures and styles inside, nothing that runs, nothing that loads.
(async function () {
  let left = 9e6; const links = new Map()
  const fetched = async (url, asText) => {
    try { const r = await fetch(url, { credentials: 'include' }); if (!r.ok) return null; if (asText) { const t = await r.text(); return t.length < 2e6 ? t : null }
      const b = await r.blob(); if (b.size > 2.5e6 || b.size > left) return null; left -= b.size * 1.37
      return await new Promise(done => { const f = new FileReader(); f.onload = () => done(f.result); f.onerror = () => done(null); f.readAsDataURL(b) }) } catch (e) { return null }
  }
  const data = url => { if (!links.has(url)) links.set(url, url.startsWith('data:') ? Promise.resolve(url) : /^https?:/.test(url) ? fetched(url) : Promise.resolve(null)); return links.get(url) }
  const whole = (link, base) => { try { return new URL(link, base).href } catch (e) { return '' } }
  async function style(css, base, deep) {
    if (deep > 3) return ''
    let before = ''
    for (const m of [...css.matchAll(/@import\s+(?:url\()?\s*["']?([^"')\s;]+)["']?\s*\)?([^;]*);/g)]) { const u = whole(m[1], base), t = await fetched(u, true), when = m[2].trim(); css = css.replace(m[0], ''); if (t) { const s = await style(t, u, deep + 1); before += when ? '@media ' + when + '{' + s + '}\n' : s + '\n' } }
    const all = [...css.matchAll(/url\(\s*(["']?)(.*?)\1\s*\)/g)], fresh = await Promise.all(all.map(m => m[2].startsWith('data:') || m[2].startsWith('#') ? m[2] : /\.(woff2?|ttf|otf|eot)([?#]|$)/i.test(m[2]) ? '' : data(whole(m[2], base))))
    let i = 0; return before + css.replace(/url\(\s*(["']?)(.*?)\1\s*\)/g, () => { const d = fresh[i++]; return d ? 'url("' + d.replace(/"/g, '%22') + '")' : 'url("")' })
  }
  const here = document.baseURI, copy = document.documentElement.cloneNode(true), was = [document.documentElement, ...document.documentElement.querySelectorAll('*')], now = [copy, ...copy.querySelectorAll('*')], jobs = [], gone = [], body = document.body
  now.forEach((e, i) => {
    const o = was[i], n = e.localName
    // What is hidden stays out, ads above all.
    if (body && o !== body && body.contains(o) && n !== 'style' && n !== 'link' && getComputedStyle(o).display === 'none') { gone.push(e); return }
    for (const a of [...e.attributes]) if (a.name.startsWith('on')) e.removeAttribute(a.name)
    if (n === 'img') { const src = o.currentSrc || o.src || ''; e.removeAttribute('srcset'); e.removeAttribute('loading'); e.removeAttribute('src'); if (src) jobs.push(data(src).then(d => { if (d) e.setAttribute('src', d) })) }
    else if (n === 'link' && /stylesheet/i.test(e.rel || e.getAttribute('rel') || '')) { const u = o.href, media = e.getAttribute('media'); jobs.push(fetched(u, true).then(async t => { const s = document.createElement('style'); s.textContent = t ? await style(t, u, 0) : ''; if (media) s.setAttribute('media', media); e.replaceWith(s) })) }
    else if (n === 'style') jobs.push(style(o.textContent, here, 0).then(t => { e.textContent = t }))
    else if (n === 'a' && o.href) e.setAttribute('href', String(o.href.baseVal || o.href))
    else if (n === 'input' && (o.type === 'password' || o.type === 'hidden')) e.removeAttribute('value')
    if (e.hasAttribute && e.hasAttribute('style') && /url\(/.test(e.getAttribute('style'))) jobs.push(style(e.getAttribute('style'), here, 0).then(t => e.setAttribute('style', t)))
  })
  gone.forEach(e => e.remove()); await Promise.all(jobs)
  copy.querySelectorAll('script,iframe,frame,object,embed,link,base,meta[http-equiv],source,video,audio,template,noscript').forEach(e => e.remove())
  const head = copy.querySelector('head') || copy, put = (name, value) => { const m = document.createElement('meta'); m.setAttribute(name, value[0]); if (value[1]) m.setAttribute('content', value[1]); head.prepend(m) }
  put('http-equiv', ['Content-Security-Policy', "default-src 'none'; img-src data:; style-src 'unsafe-inline'; form-action 'none'"]); put('charset', ['utf-8'])
  return '<!DOCTYPE html>\n' + copy.outerHTML
})()
