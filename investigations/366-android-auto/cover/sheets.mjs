// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// node sheets.mjs <png folder> <html folder>: lays the drawn covers out as sheets. Nothing glucose is drawn here.
import { readFileSync, writeFileSync } from 'fs';
const [, , png, html] = process.argv;
const measured = Object.fromEntries(JSON.parse(readFileSync(`${png}/measured.json`)).map(m => [m.file, m]));
const L = {
  A: 'big-mini-m1', A2: 'bigTop-mini-m2', B: 'full-mini-m2', B1: 'full-mini-m1', C: 'full-mini-m2-labels',
  D: 'full-graph-m2-labels-12h', E: 'band-mini-m1', F: 'corner-none-m0',
};
const pic = (art, look, size, scene = 'in-range', unit = 'px') => {
  const f = `${art}-${look}-${scene}`;
  if (!measured[f]) throw new Error('not drawn: ' + f);
  return `<img src="${png}/${f}.png" style="width:${size}${unit};height:${size}${unit};border-radius:${size * 0.05}${unit}">`;
};
const css = `*{box-sizing:border-box;margin:0}body{font:17px/1.35 -apple-system,"SF Pro Text",sans-serif;color:#1b1d22;background:#fff;padding:36px}
h1{font-size:34px;letter-spacing:-.4px}h2{font-size:22px;margin:34px 0 12px}p.sub{color:#555b66;margin:6px 0 22px;max-width:1150px}
img{display:block}.row{display:flex}.dark{background:#0e1014;color:#e9ebef}.light{background:#e6e9ee;color:#1b1d22}
b.k{display:inline-block;background:#1b1d22;color:#fff;border-radius:8px;padding:0 9px;margin-right:7px}
.rec{background:#1f8a4c;color:#fff;border-radius:20px;font-size:13px;font-weight:600;padding:2px 10px;margin-left:6px;vertical-align:2px;white-space:nowrap}
.small{font-size:14.5px;color:#555b66}.dark .small{color:#a3a8b3}`;
const page = (name, width, body, extra = '') =>
  writeFileSync(`${html}/${name}.html`, `<!doctype html><meta charset=utf-8><style>${css}${extra}</style><body style="width:${width}px">${body}<script>document.title = Math.ceil(document.body.getBoundingClientRect().height)</script>`);

// 1. the options
const tile = (k, title, text, rec) => `<div class=tile><div class="dark q">${pic('busy', L[k], 186)}${pic('dark', L[k], 186)}</div>
<div class="light q">${pic('light', L[k], 186)}${pic('face', L[k], 186)}</div>
<div style="padding:12px 2px 0"><b class=k>${k.replace(/(\d)/, '·$1')}</b><b>${title}</b>${rec ? '<span class=rec>Recommended</span>' : ''}<div class=small style="margin-top:4px">${text}</div></div></div>`;
const no = (look, title, why) => `<div style="width:182px">${pic('busy', look, 182)}<div style="padding-top:8px;font-size:15px"><b>${title}</b><div class=small>${why}</div></div></div>`;
page('1-options', 1764, `<h1>Glucose on the music's cover: the options</h1>
<p class=sub>Drawn with Sukrara's renderer (the Mac's, with Android's number font). Made-up covers and values. Each option on a busy, a dark, a light and a portrait cover, with dark and light around it. The metrics are the person's own main and second: here active insulin and time in range.</p>
<div class=grid>
${tile('A', 'Big number', 'The number takes 41 % of the height. Under it the arrow, the mini graph and the main metric.', 1)}
${tile('A2', 'Big number, two metrics', 'The arrow and the main metric move over the number. The most it can hold.')}
${tile('B', 'Mini graph', 'The mini graph is the largest thing; the number is 40 % smaller than in A.')}
${tile('B1', 'Mini graph, main metric', 'The same with <i>Metrics shown</i> at <i>Only 1</i>.')}
${tile('C', 'Mini graph with axis labels', 'Where your range starts and ends, and how long ago. The marks never move: the axis always ends now.')}
${tile('D', 'Graph', "The app's graph with its own time shown (12 h here), its labels and range colours.")}
${tile('E', 'Lower half', 'Half of the cover stays as it is. Room for the main metric only.')}
${tile('F', 'Corner', 'Most of the cover stays. Number and arrow only.')}
</div>
<h2>Tried and dropped</h2>
<div class=row style="gap:29px;align-items:flex-start">
${no('card-graph-m2-labels-12h', "The app's overview as it is", 'Needs no new drawing, but its number is less than half of A’s.')}
${no('full-graph-m1', 'Graph, no labels', 'The renderer cuts the newest dot in half at the edge.')}
${no('full-graph-m2-labels', 'Graph of 3 h', 'Flat: its scale always spans 48 to 258 or more. The mini graph shows 3 h better.')}
${no('band-mini-m2', 'Lower half, two metrics', 'The number shrinks to almost half.')}
${no('band-mini-m1-labels', 'Lower half, labels', 'The labels squash the graph.')}
${no('band-graph-m1', 'Lower half, graph', 'Flat, and too low for its labels.')}
${no('corner-mini-m1', 'Corner with more', 'Covers more than half: E does it better.')}
${no('big-mini-m2', 'Big number, both metrics below', 'No room left for the mini graph.')}
</div>`, `.grid{display:grid;grid-template-columns:repeat(4,402px);gap:30px 28px}.q{display:flex;gap:10px;padding:10px}.q.dark{border-radius:14px 14px 0 0}.q.light{border-radius:0 0 14px 14px}`);

// 2 and 3. true size: 10 px a mm, saved at 254 dpi
const mm = v => v * 10;
const needs = { near: { number: 8.3, arrow: 8.3, metric: 3.3, label: 3.3 }, cluster: { number: 8.9, arrow: 8.9, metric: 3.5, label: 3.5 } };
const names = { number: 'number', arrow: 'arrow', metric: 'metric', label: 'labels' };
const check = (art, look, side, scene = 'in-range') => {
  const need = side === 23 ? needs.cluster : needs.near;
  const m = measured[`${art}-${look}-${scene}`];
  return Object.keys(need).filter(k => m[k] > 0).map(k => {
    const v = m[k] * side / 100, ok = v >= need[k];
    return `<span class="${ok ? 'ok' : 'bad'}">${names[k]} ${v.toFixed(1)}</span>`;
  }).join(' ');
};
const real = (k, art, side) => `<div style="width:${mm(side)}px">${pic(art, L[k], mm(side))}<div class=cap><b>${k.replace(/(\d)/, '·$1')}</b> ${check(art, L[k], side)}</div></div>`;
const tcss = `body{padding:0;font-size:32px}.pad{padding:60px}h1{font-size:62px}h2{font-size:44px;margin:0 0 30px}p.sub{font-size:33px;max-width:none;margin:14px 0 0;color:inherit;opacity:.75}
.cap{font-size:25px;padding-top:12px;line-height:1.35}.ok{color:#1f8a4c;white-space:nowrap}.bad{color:#c22f2a;white-space:nowrap;text-decoration:underline dotted}.dark .ok{color:#59d98c}.dark .bad{color:#ff8078}
.card{width:856px;height:540px;border:4px dashed currentColor;border-radius:32px;display:flex;align-items:center;justify-content:center;text-align:center;font-size:32px;opacity:.7;flex:none}`;
const bank = '<div class=card>A bank card is this big.<br>If yours isn’t, zoom until it is.<br>Then look from 70 cm (the cluster: 75).</div>';
const legend = 'Heights in mm. <span class=ok>Green</span> can be read at 70 cm (number and arrow at least 8.3 mm, small text 3.3 mm), <span class=bad>red</span> can’t.';
page('2-true-size-large', 3456, `<div class="pad dark"><div class=row style="justify-content:space-between;gap:60px"><div><h1>True size: a large screen, night</h1>
<p class=sub>GWM Ora 5, 14.6 inches: 81 mm, if the cover is a quarter of the screen’s width as in Android Auto’s new look (to be measured in the car). ${legend}</p></div>${bank}</div>
<div class=row style="gap:32px;margin-top:50px">${real('A', 'dark', 81)}${real('A2', 'busy', 81)}${real('B', 'face', 81)}${real('C', 'light', 81)}</div></div>
<div class="pad light"><h2>Day</h2><div class=row style="gap:32px">${real('A', 'light', 81)}${real('D', 'face', 81)}${real('E', 'busy', 81)}${real('F', 'face', 81)}</div></div>`, tcss);

const screen = (k, art, night) => {
  const s = 44, bg = night ? '#0c0e12' : '#dfe3e9', card = night ? '#1c1f26' : '#ffffff', ink = night ? '#e9ebef' : '#1b1d22';
  const land = night ? '#20262e' : '#cfd9d2', road = night ? '#3a434f' : '#ffffff';
  return `<div style="width:1770px;height:1000px;background:${bg};border-radius:24px;padding:20px;display:flex;gap:20px;color:${ink};border:6px solid #33363d">
<div style="flex:1;border-radius:24px;background:linear-gradient(115deg,transparent 46%,${road} 46%,${road} 51%,transparent 51%),linear-gradient(20deg,transparent 60%,${road} 60%,${road} 63%,transparent 63%),${land}"></div>
<div style="width:520px;background:${card};border-radius:24px;padding:40px;display:flex;flex-direction:column">${pic(art, L[k], mm(s))}
<div style="font-size:42px;font-weight:600;margin-top:36px">Market Day</div><div style="font-size:34px;opacity:.7">The Tin Hats</div>
<div style="display:flex;justify-content:space-between;margin-top:auto;font-size:76px;padding:0 20px"><span>⏮&#xFE0E;</span><span>⏸&#xFE0E;</span><span>⏭&#xFE0E;</span></div></div></div>`;
};
const keys = ['A', 'A2', 'B', 'C', 'E', 'F'];  // D's sizes are C's
const arts = ['dark', 'busy', 'busy', 'face', 'light', 'face'];
const two = (side, gap) => `<div style="display:grid;grid-template-columns:repeat(3,${mm(Math.max(side, 38))}px);gap:${gap}">${keys.map((k, i) => real(k, arts[i], side)).join('')}</div>`;
page('3-true-size-small', 3456, `<div class="pad dark"><div class=row style="justify-content:space-between;gap:60px"><div><h1>True size: a small screen</h1>
<p class=sub>Toyota Yaris, 8 inches. The two screens are sketches, not captures: the map and the card are only there for the size. 44 mm is a quarter of this screen’s width. D’s sizes are C’s. ${legend}</p></div>${bank}</div>
<div class=row style="gap:60px;margin-top:50px">${screen('A', 'busy', true)}<div><h2>44 mm, night</h2>${two(44, '34px 50px')}</div></div></div>
<div class="pad light"><div class=row style="gap:60px">${screen('A', 'busy', false)}<div><h2>28 mm: a small card (assumed, to be measured), day</h2>${two(28, '34px 50px')}</div></div></div>`, tcss);

// 2b. the instrument cluster: 23 mm at 75 cm, a badge on the top right corner
const badge = `<div style="position:absolute;left:75.5%;top:4%;width:20.5%;height:20.5%;border-radius:22%;background:#fff;color:#111;display:flex;align-items:center;justify-content:center;font-size:32px">♪</div>`;
const slot = (k, art, scene = 'in-range') => `<div style="width:400px"><div style="display:flex;flex-direction:column;align-items:center;background:#05070d;border:3px solid #232936;border-radius:24px;padding:40px 20px 26px"><div style="position:relative">${pic(art, L[k], mm(23), scene)}${badge}</div>
<div style="font-size:50px;font-weight:600;line-height:1.1;margin-top:22px">Low Light</div><div style="font-size:38px;opacity:.75">Ida Moor</div></div><div class=cap><b>${k.replace(/(\d)/, '·$1')}</b> ${scene === 'old' ? 'old: small on purpose' : scene === 'gone' ? 'too old: no number' : check(art, L[k], 23, scene)}</div></div>`;
page('2-true-size-cluster', 3456, `<div class="pad dark"><div class=row style="justify-content:space-between;gap:60px"><div><h1>True size: the instrument cluster</h1>
<p class=sub>GWM Ora 5: the cover beside the speed is about 23 mm and has a badge on its top right corner (from a press photo with CarPlay; with Android Auto likely, not tried). Sketches of that slot, not captures. Look from 75 cm: there the number needs 8.9 mm, small text 3.5 mm.</p></div>${bank}</div>
<h2 style="margin-top:50px">Every style</h2><div style="display:grid;grid-template-columns:repeat(7,400px);gap:44px 50px">${['A', 'A2', 'B', 'C', 'D', 'E', 'F'].map((k, i) => slot(k, ['dark', 'busy', 'busy', 'face', 'light', 'busy', 'face'][i])).join('')}</div>
<h2 style="margin-top:60px">A in its hard cases</h2><div style="display:grid;grid-template-columns:repeat(7,400px);gap:44px 50px">${[['mmol', ''], ['very-high', ''], ['three-digits-double-down', ''], ['very-low', ''], ['late', ''], ['old', ''], ['gone', '']].map(([sc]) => slot('A', 'dark', sc)).join('')}</div></div>`, tcss);

// 4. the states
const st = [['very-low', 'Very low'], ['low', 'Low'], ['in-range', 'In range'], ['high', 'High'], ['very-high', 'Very high, rising fast'],
  ['three-digits-double-down', 'Three digits, falling fast'], ['mmol', 'mmol/L'], ['no-pump', 'No pump: time in range'], ['pump-stopped', 'Insulin stopped'],
  ['late', 'Reading 3 min old: its time shows'], ['old', '11 min old: struck, grey, no arrow'], ['gone', '34 min old: no number'], ['warm-up', 'New sensor warming up'], ['none', 'No readings yet']];
const cell = (art, look, s, t, w) => `<div style="width:${w}px">${pic(art, look, w, s)}<div class=small style="padding-top:7px">${t}</div></div>`;
const key = ['very-low', 'very-high', 'mmol', 'no-pump', 'late', 'old', 'gone'];
page('4-states', 1810, `<div class=dark style="padding:36px"><h1>Every state</h1><p class=sub style="color:#a3a8b3">The renderer decides them all, as in the app: colour, strike, time and words. An old value is never green, never has an arrow and is never the biggest thing; its graph dims.</p>
<h2 style="margin-top:0"><b class=k style="background:#fff;color:#111">A</b>Big number</h2><div style="display:grid;grid-template-columns:repeat(7,232px);gap:22px 18px">${st.map(([s, t]) => cell('dark', L.A, s, t, 232)).join('')}</div></div>
<div class=light style="padding:36px">${[['A2', 'Big number, two metrics', 'dark'], ['B', 'Mini graph'], ['D', 'Graph'], ['E', 'Lower half'], ['F', 'Corner']].map(([k, t, art = 'face'], i) => `<h2 style="margin-top:${i ? 28 : 0}px"><b class=k>${k.replace('2', '·2')}</b>${t}</h2><div style="display:grid;grid-template-columns:repeat(7,232px);gap:18px">${key.map(s => cell(art, L[k], s, st.find(x => x[0] === s)[1], 232)).join('')}</div>`).join('')}</div>`,
`body{padding:0}`);

// 5. the settings
const looks = n => [[n > 1 ? 'bigTop-mini-m2' : 'big-mini-m1', 'Big number', 1], [`full-mini-m${n}`, 'Mini graph'], [`full-graph-m${n}-labels-12h`, 'Graph'], ['band-mini-m1', 'Lower half'], ['corner-none-m0', 'Corner']];
const phone = (dark, picked, labels, n) => {
  const c = dark ? { bg: '#111318', g: '#1d2027', ink: '#e3e2e9', soft: '#c4c6d0', acc: '#b1c5ff', on: '#b1c5ff', knob: '#152e60', line: '#8e9099' }
    : { bg: '#eeedf4', g: '#faf8ff', ink: '#1a1b21', soft: '#45464f', acc: '#475d92', on: '#475d92', knob: '#fff', line: '#757780' };
  const sw = on => `<span style="display:block;flex:none;width:52px;height:32px;border-radius:16px;background:${on ? c.on : 'transparent'};border:${on ? 0 : 2}px solid ${c.line};position:relative"><i style="position:absolute;top:${on ? 4 : 6}px;${on ? 'right:4px' : 'left:6px'};width:${on ? 24 : 16}px;height:${on ? 24 : 16}px;border-radius:50%;background:${on ? c.knob : c.line}"></i></span>`;
  const grey = picked !== 'full-mini-m2';
  const cover = picked === 'full-mini-m2' && labels ? 'full-mini-m2-labels' : picked;
  return `<div style="width:412px;height:1080px;background:${c.bg};color:${c.ink};border-radius:36px;border:8px solid #2a2c33;overflow:hidden;font:16px/1.4 Roboto,-apple-system,sans-serif;padding:26px 16px">
<div style="display:flex;gap:22px;align-items:center;font-size:27px;padding:4px 8px 18px"><svg width=24 height=24 viewBox="0 0 24 24" fill="${c.ink}"><path d="M20 11H7.8l5.6-5.6L12 4l-8 8 8 8 1.4-1.4L7.8 13H20z"/></svg>Album covers</div>
<div style="background:${dark ? '#2c4678' : '#d9e2ff'};color:${dark ? '#d9e2ff' : '#2f4578'};border-radius:28px;padding:16px 20px;display:flex;align-items:center;gap:14px;font-size:18px"><div style="flex:1">Glucose on album covers<div style="font-size:14px;opacity:.85">In the car, on the cover of what’s playing</div></div>${sw(true)}</div>
<div style="background:${c.g};border-radius:24px;margin-top:14px;padding:16px;display:flex;flex-direction:column;align-items:center;gap:12px">${pic('face', cover, 220)}
<div style="display:flex;border:1px solid ${c.line};border-radius:20px;font-size:14px;overflow:hidden"><span style="background:${dark ? '#2c4678' : '#d9e2ff'};padding:6px 18px">Example</span><span style="padding:6px 18px">Your data</span></div></div>
<div style="color:${c.acc};font-weight:500;font-size:14px;padding:18px 8px 8px">Look</div>
<div style="background:${c.g};border-radius:24px;padding:14px 12px;display:grid;grid-template-columns:repeat(3,1fr);gap:14px 8px">${looks(n).map(([l, t, rec]) => `<div style="display:flex;flex-direction:column;align-items:center;font-size:13.5px;text-align:center;line-height:1.25"><span style="padding:3px;border-radius:11px;border:3px solid ${l === picked ? c.acc : 'transparent'}">${pic('face', l, 92)}</span><span style="margin-top:4px;${l === picked ? `font-weight:600;color:${c.acc}` : ''}">${t}</span>${rec ? `<span style="font-size:11.5px;color:${c.soft}">Recommended</span>` : ''}</div>`).join('')}</div>
<div style="background:${c.g};border-radius:24px 24px 4px 4px;margin-top:14px;padding:14px 20px;display:flex;align-items:center;gap:14px"><div style="flex:1;font-size:17px"><span style="opacity:${grey ? 0.38 : 1}">Axis labels</span><div style="font-size:14px;color:${c.soft};opacity:${grey ? 0.5 : 1}">Your range and how long ago</div>${grey ? `<div style="font-size:14px;color:${c.soft}">Needs the Mini graph look</div>` : ''}</div><span style="opacity:${grey ? 0.38 : 1}">${sw(labels)}</span></div>
<div style="background:${c.g};border-radius:4px 4px 24px 24px;margin-top:2px;padding:14px 20px;font-size:17px">Metrics shown<div style="font-size:14px;color:${c.soft}">${n > 1 ? 'Up to 2' : 'Only 1'}</div></div></div>`;
};
const choice = (look, title, text, rec) => `<div style="width:144px">${pic('face', look, 144)}<div style="padding-top:7px;font-size:15px"><b>${title}</b>${rec ? '<span class=rec style="font-size:11px;margin-left:4px">Default</span>' : ''}<div class=small>${text}</div></div></div>`;
page('5-settings', 1764, `<h1>The settings: one new page, three new choices</h1><p class=sub>A sketch, not the app. A main switch, <i>Look</i> and <i>Axis labels</i> are new. <i>Metrics shown</i> already exists per place (notification, widgets): the cover becomes one more place. Which metrics, your ranges, the unit, the arrow’s look and the time shown come from the app, never asked again.</p>
<div class=row style="gap:44px;align-items:flex-start">${phone(false, 'big-mini-m1', false, 1)}${phone(true, 'full-mini-m2', true, 2)}
<div style="flex:1"><h2 style="margin-top:0">Look</h2><div class=row style="gap:14px">${choice('big-mini-m1', 'Big number', 'Número grande', 1)}${choice('full-mini-m2', 'Mini graph', 'Minigráfica')}${choice('full-graph-m2-labels-12h', 'Graph', 'Gráfica')}${choice('band-mini-m1', 'Lower half', 'Mitad inferior')}${choice('corner-none-m0', 'Corner', 'Esquina')}</div>
<h2>Axis labels · Etiquetas de los ejes</h2><div class=row style="gap:14px">${choice('full-mini-m2', 'Off', 'Can’t be read on a small screen', 1)}${choice('full-mini-m2-labels', 'On', 'For a large screen')}</div>
<h2>Metrics shown · Métricas visibles</h2><div class=row style="gap:14px">${choice('big-mini-m0', 'None', 'Only your glucose')}${choice('big-mini-m1', 'Only 1', 'The main one', 1)}${choice('bigTop-mini-m2', 'Up to 2', 'The main and the second')}<div class=small style="width:260px;padding:4px 0 0 14px">And <i>Same as the app</i>, as every place has: as many as fit.</div></div>
<h2>Not asked, on purpose</h2><ul style="padding-left:20px;font-size:16px"><li>How dark the cover gets: always as dark as the app’s dark background.</li><li>Day or night: the same picture works in both.</li><li>The hours of <i>Graph</i>: the app’s <i>Time shown</i>.</li><li>Labels on <i>Graph</i>: it always has them, as everywhere.</li><li>With <i>Corner</i>, <i>Metrics shown</i> is greyed: <i>No room in the corner</i>.</li></ul>
</div></div>`);
