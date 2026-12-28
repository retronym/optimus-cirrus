// Stands in for what Claude's dashboard page provides: the data, redrawing, and the few d3 functions the page uses.
const d3 = (() => {
  const val = (v, d, i) => typeof v === 'function' ? v(d, i) : v;
  class Sel {
    constructor(nodes, parent) { this.n = nodes; this.p = parent; }
    each(f) { this.n.forEach((e, i) => f(e, e.__d, i)); return this; }
    attr(k, v) { return this.each((e, d, i) => { const x = val(v, d, i); x === null || x === undefined ? e.removeAttribute(k) : e.setAttribute(k, x); }); }
    style(k, v) { return this.each((e, d, i) => { const x = val(v, d, i); x === null ? e.style.removeProperty(k) : e.style.setProperty(k, x); }); }
    text(v) { return this.each((e, d, i) => { e.textContent = val(v, d, i); }); }
    append(tag) { return new Sel(this.n.map((e) => { const c = make(tag, e); c.__d = e.__d; e.append(c); return c; })); }
    filter(f) { return new Sel(this.n.filter((e, i) => f(e.__d, i))); }
    on(types, f) { return this.each((e, d) => types.split(' ').forEach((t) => e.addEventListener(t, (ev) => f(ev, d)))); }
    node() { return this.n[0]; }
    selectAll() { const p = this.n[0]; return {data: (rows) => ({join: (tag) => new Sel(rows.map((d) => { const c = make(tag, p); c.__d = d; p.append(c); return c; }))})}; }
  }
  const NS = 'http://www.w3.org/2000/svg';
  const make = (tag, parent) => tag === 'svg' || parent && parent.namespaceURI === NS ? document.createElementNS(NS, tag) : document.createElement(tag);
  const group = (rows, key) => { const m = new Map(); for (const r of rows) { const k = key(r); m.has(k) ? m.get(k).push(r) : m.set(k, [r]); } return m; };
  class Node {
    constructor(data, depth, kids) { this.data = data; this.depth = depth; const c = kids(data); if (c) this.children = [...c].map((d) => new Node(d, depth + 1, kids)); }
    sum(f) { this.value = +f(this.data) || 0; for (const c of this.children || []) { c.sum(f); this.value += c.value; } return this; }
    sort(f) { if (this.children) { this.children.sort(f); this.children.forEach((c) => c.sort(f)); } return this; }
    leaves() { return this.children ? this.children.flatMap((c) => c.leaves()) : [this]; }
  }
  // Rows of near-square cells, largest first.
  const squarify = (kids, x0, y0, x1, y1) => {
    let total = kids.reduce((s, k) => s + k.value, 0), at = 0;
    while (at < kids.length) {
      const w = x1 - x0, h = y1 - y0, wide = w >= h, side = wide ? h : w, scale = w * h / total;
      const worst = (row) => { const s = row.reduce((a, k) => a + k.value, 0) * scale, t = s / side; return Math.max(...row.map((k) => { const l = k.value * scale / t; return Math.max(t / l, l / t); })); };
      let row = [kids[at]]; while (at + row.length < kids.length && worst([...row, kids[at + row.length]]) <= worst(row)) row.push(kids[at + row.length]);
      const sum = row.reduce((a, k) => a + k.value, 0), thick = sum * scale / side; let p = wide ? y0 : x0;
      for (const k of row) { const len = k.value * scale / thick; Object.assign(k, wide ? {x0, x1: x0 + thick, y0: p, y1: p + len} : {y0, y1: y0 + thick, x0: p, x1: p + len}); p += len; }
      if (wide) x0 += thick; else y0 += thick; total -= sum; at += row.length;
    }
  };
  const treemap = () => {
    let size = [1, 1], inner = 0, top = () => 0;
    const run = (root) => {
      Object.assign(root, {x0: 0, y0: 0, x1: size[0], y1: size[1]});
      const go = (n) => { if (!n.children) return; const h = inner / 2, d = n.depth ? h : 0; squarify(n.children, n.x0 - h + 0 * d, n.y0 - h + top(n), n.x1 + h, n.y1 + h); n.children.forEach((c) => { c.x0 += h; c.y0 += h; c.x1 -= h; c.y1 -= h; go(c); }); };
      go(root); const all = [root]; for (const n of all) { for (const k of ['x0', 'y0', 'x1', 'y1']) n[k] = Math.round(n[k]); all.push(...(n.children || [])); } return root;
    };
    run.size = (s) => { size = s; return run; }; run.paddingInner = (v) => { inner = v; return run; }; run.paddingTop = (f) => { top = f; return run; }; run.round = () => run;
    return run;
  };
  return {
    create: (tag) => new Sel([make(tag)]), select: (e) => new Sel([e]), group, groups: (r, k) => [...group(r, k)],
    sum: (r, f) => r.reduce((s, x) => s + (+f(x) || 0), 0), max: (r, f) => Math.max(...r.map(f)), format: () => (v) => Number(v).toLocaleString('en'),
    pointer: (ev, el) => { const b = el.getBoundingClientRect(); return [ev.clientX - b.left, ev.clientY - b.top]; },
    scaleLinear: ([a, b], [c, d]) => (v) => c + (v - a) / (b - a) * (d - c), hierarchy: (d, kids) => new Node(d, 0, kids), treemap,
  };
})();
const dash = (() => {
  const sets = JSON.parse(document.getElementById('dash-data').textContent), draws = new Map();
  const dark = matchMedia('(prefers-color-scheme: dark)');
  const draw = (name, f) => { if (f) draws.set(name, f); document.querySelectorAll(`[data-draw="${name}"]`).forEach((e) => { draws.get(name)?.(e); if (f) sizes.observe(e); }); };
  const widths = new WeakMap(), sizes = new ResizeObserver((all) => all.forEach(({target: e}) => {
    const w = e.clientWidth, was = widths.get(e); widths.set(e, w);
    if (was !== undefined && w && w !== was) requestAnimationFrame(() => draws.get(e.dataset.draw)?.(e));
  }));
  return {
    data: (id) => sets[id] ? {status: 'ok', data: sets[id]} : {status: 'error'}, draw, colors: dark.matches ? ['#338ced', '#e76624'] : ['#257de0', '#f47230'],
    setLink: (h) => { try { history.replaceState(null, '', '#' + h); } catch (e) { /* not allowed in some frames */ } },
  };
})();
