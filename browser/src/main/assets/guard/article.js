(function () {
  var a; try { a = new Readability(document.cloneNode(true), { serializer: function (e) { return e }, charThreshold: 250 }).parse() } catch (e) { return null } if (!a || !a.content) return null;
  var out = [], text = '', kind = 'p', kinds = { H1: 'h', H2: 'h', H3: 'h', H4: 'h', H5: 'h', H6: 'h', LI: 'l', DT: 'l', DD: 'l', TR: 'l', BLOCKQUOTE: 'q', PRE: 'c' }, block = /^(P|DIV|SECTION|ARTICLE|UL|OL|DL|TABLE|TBODY|THEAD|HR|FIGURE|MAIN|HEADER|FOOTER|ASIDE)$/, no = /^(SCRIPT|STYLE|NOSCRIPT|SVG|svg|IFRAME|VIDEO|AUDIO|BUTTON|FORM|FIGCAPTION|TEMPLATE)$/;
  function flush() { var t = kind === 'c' ? text.replace(/\s+$/, '') : text.replace(/\s+/g, ' ').trim(); if (t) out.push([kind, t]); text = '' }
  function walk(n) { for (var c = n.firstChild; c; c = c.nextSibling) { if (c.nodeType === 3) text += c.nodeValue; else if (c.nodeType === 1 && !no.test(c.tagName)) { if (c.tagName === 'BR') { if (kind === 'c') text += '\n'; else flush(); continue } var k = kinds[c.tagName]; if (k || block.test(c.tagName)) { flush(); var was = kind; if (k) kind = k; walk(c); flush(); kind = was } else { if (c.tagName === 'TD' || c.tagName === 'TH') text += ' '; walk(c) } } } }
  walk(a.content); flush(); return JSON.stringify({ name: a.title || document.title, by: a.byline || '', pieces: out })
})()
