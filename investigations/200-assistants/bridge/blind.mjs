// Sukrara — https://github.com/mauriciabad/sukrara
// Copyright (C) 2026 Maurici Abad
// SPDX-License-Identifier: GPL-3.0-or-later
// The middle box: routes by the TLS ClientHello's server name to the phone that dialled out. Never has a key.
import net from 'node:net'
const phones = new Map(); export const seen = []; export const stats = { conns: 0, up: 0, down: 0 }
const frame = (id, type, buf = Buffer.alloc(0)) => { const h = Buffer.alloc(9); h.writeUInt32BE(id, 0); h[4] = type; h.writeUInt32BE(buf.length, 5); return Buffer.concat([h, buf]) }
export function deframer(on) { let b = Buffer.alloc(0); return d => { b = Buffer.concat([b, d]); while (b.length >= 9) { const n = b.readUInt32BE(5); if (b.length < 9 + n) return; on(b.readUInt32BE(0), b[4], b.subarray(9, 9 + n)); b = b.subarray(9 + n) } } }
export { frame }
export function sni(b) { // null = need more, '' = none
  if (b.length < 5) return null; if (b[0] !== 22) return ''; if (b.length < 5 + b.readUInt16BE(3)) return null
  let p = 5 + 4 + 2 + 32; p += 1 + b[p]; p += 2 + b.readUInt16BE(p); p += 1 + b[p]; const end = p + 2 + b.readUInt16BE(p); p += 2
  while (p + 4 <= end) { const t = b.readUInt16BE(p), n = b.readUInt16BE(p + 2); p += 4; if (t === 0) return b.toString('ascii', p + 5, p + 5 + b.readUInt16BE(p + 3)); p += n } return '' }
export function start(pubPort, phonePort) {
  net.createServer(s => { let name, streams = new Map(); s.on('error', () => {})
    s.on('data', deframer((id, t, d) => { if (t === 0) { name = d.toString(); phones.set(name, { s, streams }) } else if (t === 1) { stats.down += d.length; seen.push(Buffer.from(d)); streams.get(id)?.write(d) } else streams.get(id)?.end() }))
    s.on('close', () => name && phones.delete(name)) }).listen(phonePort, '127.0.0.1')
  let next = 1
  net.createServer(c => { let head = Buffer.alloc(0), phone, id; stats.conns++; c.on('error', () => {})
    c.on('data', d => { stats.up += d.length; seen.push(Buffer.from(d)); if (phone) return phone.s.write(frame(id, 1, d)); head = Buffer.concat([head, d]); const n = sni(head); if (n === null) return
      phone = phones.get(n); if (!phone) return c.destroy(); id = next++; phone.streams.set(id, c); phone.s.write(frame(id, 1, head)) })
    c.on('close', () => { if (phone) { phone.streams.delete(id); phone.s.write(frame(id, 2)) } }) }).listen(pubPort, '127.0.0.1') }
