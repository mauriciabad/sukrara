// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
import net from 'node:net'; import tls from 'node:tls'; import https from 'node:https'; import fs from 'node:fs'; import { Duplex } from 'node:stream'
import { start, frame, deframer, seen, stats } from './blind.mjs'
const [chatMs, phoneMs] = process.argv.slice(2).map(Number) // one-way delays
const key = fs.readFileSync('phone.key'), cert = fs.readFileSync('phone.crt')
start(20443, 20444)
// delay proxy: adds a one-way delay each direction (a pretend network)
const delay = (from, to, ms) => net.createServer(a => { const b = net.connect(to, '127.0.0.1'); for (const [x, y] of [[a, b], [b, a]]) { x.on('data', d => setTimeout(() => y.writable && y.write(d), ms)); x.on('close', () => setTimeout(() => y.end(), ms)); x.on('error', () => {}) } }).listen(from, '127.0.0.1')
delay(21443, 20443, chatMs); delay(21444, 20444, phoneMs); await new Promise(r => setTimeout(r, 200))
// the pretend phone: dials out, ends TLS itself, answers MCP
const up = net.connect(21444, '127.0.0.1'), streams = new Map(); up.write(frame(0, 0, Buffer.from('k7f3.bridge.test')))
up.on('data', deframer((id, t, d) => { let s = streams.get(id); if (t === 2) { s?.push(null); return streams.delete(id) }
  if (!s) { s = new Duplex({ read() {}, write(b, e, cb) { up.write(frame(id, 1, b)); cb() } }); streams.set(id, s)
    const t2 = new tls.TLSSocket(s, { isServer: true, key, cert, ALPNProtocols: ['http/1.1'] }); t2.on('error', () => {}); app.emit('connection', t2) }
  s.push(Buffer.from(d)) }))
import http from 'node:http'
const app = http.createServer((q, r) => { let b = ''; q.on('data', d => b += d).on('end', () => { const m = JSON.parse(b); r.setHeader('content-type', 'application/json'); r.end(JSON.stringify({ jsonrpc: '2.0', id: m.id, result: { resultType: 'complete', content: [{ type: 'text', text: 'SECRETGLUCOSE 123 mg/dL, steady, 1 minute ago' }] } })) }) })
await new Promise(r => setTimeout(r, 500))
const call = agent => new Promise((ok, no) => { const t = performance.now(); const q = https.request({ host: '127.0.0.1', port: 21443, servername: 'k7f3.bridge.test', ca: cert, agent, method: 'POST', path: '/mcp', headers: { 'content-type': 'application/json', authorization: 'Bearer SECRETTOKEN' } }, r => { let b = ''; r.on('data', d => b += d).on('end', () => ok([performance.now() - t, b])) }); q.on('error', no); q.end(JSON.stringify({ jsonrpc: '2.0', id: 1, method: 'tools/call', params: { name: 'glucose_now' } })) })
const med = a => a.sort((x, y) => x - y)[a.length >> 1].toFixed(0)
const cold = [], warm = []; let body
for (let i = 0; i < 20; i++) { const [t, b] = await call(new https.Agent({ keepAlive: false, maxCachedSessions: 0 })); cold.push(t); body = b }
const ka = new https.Agent({ keepAlive: true, maxSockets: 1 }); await call(ka); for (let i = 0; i < 20; i++) warm.push((await call(ka))[0])
const all = Buffer.concat(seen); console.log({ oneWayMs: { chatToMiddle: chatMs, middleToPhone: phoneMs }, medianNewConnectionMs: med(cold), medianOpenConnectionMs: med(warm), bytesPerNewCall: Math.round((stats.up + stats.down) / stats.conns), middleSawGlucose: all.includes('SECRETGLUCOSE'), middleSawToken: all.includes('SECRETTOKEN'), middleSawName: all.includes('k7f3.bridge.test'), answered: JSON.parse(body).result.content[0].text })
process.exit(0)
