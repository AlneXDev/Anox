#!/usr/bin/env node
// End-to-end probe: pairs with a host, derives the same keys the phone will, and drives the
// cursor over the sealed UDP plane. Doubles as the reference implementation of the wire
// format for the Android client.
//
//   node tools/probe.mjs <host> <pair-code> [--move 200,120] [--rtt 5]

import { createECDH, createCipheriv, hkdfSync } from 'node:crypto'
import dgram from 'node:dgram'
import net from 'node:net'

const server = process.argv[2] ?? '127.0.0.1'
const code = (process.argv[3] ?? '').trim().toUpperCase()
const controlPort = Number(process.env.ANOX_PORT ?? 47632)

const INFO_C2H = Buffer.from('anox v1 client->host')

function arg(name, fallback) {
  const index = process.argv.indexOf(`--${name}`)
  return index === -1 ? fallback : process.argv[index + 1]
}

const [moveX, moveY] = (arg('move', '240,160')).split(',').map(Number)
const rttSamples = Number(arg('rtt', '5'))

function frame(object) {
  const body = Buffer.from(JSON.stringify(object), 'utf8')
  const head = Buffer.alloc(4)
  head.writeUInt32BE(body.length, 0)
  return Buffer.concat([head, body])
}

function decodeEvents(events) {
  const parts = [Buffer.from([events.length])]
  for (const event of events) {
    if (event.type === 'pointer') {
      const buf = Buffer.alloc(9)
      buf[0] = 1
      buf.writeFloatLE(event.dx, 1)
      buf.writeFloatLE(event.dy, 5)
      parts.push(buf)
    } else if (event.type === 'wheel') {
      const buf = Buffer.alloc(9)
      buf[0] = 3
      buf.writeFloatLE(event.dx, 1)
      buf.writeFloatLE(event.dy, 5)
      parts.push(buf)
    } else {
      throw new Error(`unsupported event ${event.type}`)
    }
  }
  return Buffer.concat(parts)
}

function sealPacket(key, prefix, counter, seq, events) {
  const header = Buffer.alloc(20)
  header.write('GR', 0, 'ascii')
  header[2] = 1
  header[3] = 1
  header.writeUInt32BE(seq >>> 0, 4)
  header.writeBigUInt64BE(BigInt(counter), 8)
  prefix.copy(header, 16)

  const nonce = Buffer.alloc(12)
  nonce.writeBigUInt64BE(BigInt(counter), 0)
  prefix.copy(nonce, 8)

  const cipher = createCipheriv('aes-256-gcm', key, nonce)
  cipher.setAAD(header)
  const body = Buffer.concat([cipher.update(decodeEvents(events)), cipher.final()])
  return Buffer.concat([header, body, cipher.getAuthTag()])
}

class FrameReader {
  constructor(socket) {
    this.buffer = Buffer.alloc(0)
    this.waiters = []
    socket.on('data', (chunk) => {
      this.buffer = Buffer.concat([this.buffer, chunk])
      this.drain()
    })
  }

  drain() {
    while (this.buffer.length >= 4) {
      const length = this.buffer.readUInt32BE(0)
      if (this.buffer.length < 4 + length) return
      const body = this.buffer.subarray(4, 4 + length)
      this.buffer = this.buffer.subarray(4 + length)
      const waiter = this.waiters.shift()
      const parsed = JSON.parse(body.toString('utf8'))
      if (waiter) waiter(parsed)
    }
  }

  next(timeoutMs = 4000) {
    return new Promise((resolve, reject) => {
      const timer = setTimeout(() => reject(new Error('timed out waiting for a frame')), timeoutMs)
      this.waiters.push((frame) => {
        clearTimeout(timer)
        resolve(frame)
      })
      this.drain()
    })
  }
}

async function main() {
  const ecdh = createECDH('prime256v1')
  const clientPublic = ecdh.generateKeys() // uncompressed SEC1, 65 bytes
  const socket = net.connect({ host: server, port: controlPort })
  const reader = new FrameReader(socket)

  await new Promise((resolve, reject) => {
    socket.once('connect', resolve)
    socket.once('error', reject)
  })

  socket.write(frame({ type: 'hello', device_name: 'probe', app_version: '0.1.0', protocol: 1 }))
  const hello = await reader.next()
  if (hello.type !== 'hello_ack') throw new Error(`unexpected: ${JSON.stringify(hello)}`)
  console.log(`host: ${hello.host_name}  monitors: ${hello.monitors}`)

  socket.write(
    frame({ type: 'pair_request', code, pubkey: clientPublic.toString('base64') }),
  )
  const pair = await reader.next()
  if (pair.type !== 'pair_ok') throw new Error(`pairing failed: ${pair.message}`)

  const salt = Buffer.from(pair.salt, 'base64')
  const prefix = Buffer.alloc(4)
  prefix.writeUInt32BE(pair.nonce_prefix >>> 0, 0)
  const hostPublic = Buffer.from(pair.host_pubkey, 'base64')
  const shared = ecdh.computeSecret(hostPublic)
  const key = Buffer.from(hkdfSync('sha256', shared, salt, INFO_C2H, 32))

  console.log(`paired. input port ${pair.input_port}`)

  const udp = dgram.createSocket('udp4')
  let counter = 1n
  let seq = 0

  const send = (events) =>
    new Promise((resolve, reject) => {
      const packet = sealPacket(key, prefix, counter, seq++, events)
      counter += 1n
      udp.send(packet, pair.input_port, server, (err) => (err ? reject(err) : resolve()))
    })

  // Round-trip latency over the control channel.
  const samples = []
  for (let i = 0; i < rttSamples; i += 1) {
    const sentAt = process.hrtime.bigint()
    socket.write(frame({ type: 'ping', ts_us: Number(sentAt / 1000n) }))
    const pong = await reader.next()
    if (pong.type !== 'pong') throw new Error('expected pong')
    samples.push(Number(process.hrtime.bigint() - sentAt) / 1e6)
    await new Promise((resolve) => setTimeout(resolve, 40))
  }
  samples.sort((a, b) => a - b)
  console.log(`rtt p50 ${samples[Math.floor(samples.length / 2)].toFixed(2)} ms`)

  // Drive the cursor in small steps, batching like the phone will.
  const steps = 60
  const dx = moveX / steps
  const dy = moveY / steps
  const startedAt = performance.now()
  for (let i = 0; i < steps; i += 1) {
    await send([{ type: 'pointer', dx, dy }])
  }
  const elapsed = performance.now() - startedAt
  console.log(`sent ${steps} packets in ${elapsed.toFixed(0)} ms (${(steps / (elapsed / 1000)).toFixed(0)} pps)`)

  // Let the host drain before the process exits.
  await new Promise((resolve) => setTimeout(resolve, 120))

  udp.close()
  socket.end()
}

main().catch((error) => {
  console.error(`probe failed: ${error.message}`)
  process.exitCode = 1
})
