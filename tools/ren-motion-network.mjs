import { createSocket } from 'node:dgram'
import { isIPv4 } from 'node:net'
import { homedir, networkInterfaces } from 'node:os'
import { mkdir, readFile, rename, writeFile, unlink } from 'node:fs/promises'
import { randomUUID } from 'node:crypto'
import path from 'node:path'

export const dir = path.join(homedir(), '.local/share/ren-motion-mcp')
const settings = path.join(dir,'profiles.json')
const local = {host:'127.0.0.1',port:39581}
export function privateAddress(ip) {
  if (!isIPv4(ip)) return false
  const [a,b] = ip.split('.').map(Number)
  return a===10 || (a===192 && b===168) || (a===172 && b>=16 && b<=31)
}

export function endpoint(host, port) {
  const [ip,inline,extra] = String(host).trim().split(':')
  const value = Number(port ?? inline ?? 39581)
  if (extra!==undefined || (ip!==local.host && !privateAddress(ip)) ||
      !Number.isInteger(value) || value<1 || value>65535) throw Error('Use a private Wi-Fi IPv4 address or 127.0.0.1 and a valid port.')
  return {host:ip,port:value}
}
export function profileName(value) {
  if (typeof value!=='string' || !/^[a-zA-Z0-9][a-zA-Z0-9_-]{0,62}$/.test(value) ||
      Object.hasOwn(Object.prototype,value)) throw Error('Invalid profile name')
  return value
}
export function credentials(name) {
  return path.join(dir,profileName(name)==='local' ? 'pair.json' : 'pair-'+name+'.json')
}
export async function readJson(file) {
  try { return JSON.parse(await readFile(file,'utf8')) }
  catch (e) { if (e.code==='ENOENT') return null; throw Error('Unreadable MCP profile. Check your local connector configuration.') }
}
export async function atomic(file, object) {
  await mkdir(dir,{recursive:true,mode:0o700})
  const tmp = file+'.'+randomUUID()+'.tmp'
  try {
    await writeFile(tmp,JSON.stringify(object),{flag:'wx',mode:0o600})
    await rename(tmp,file)
  } catch (e) { await unlink(tmp).catch(()=>{}); throw e }
}
export async function profiles() {
  const config = await readJson(settings) ?? {active:'local', hosts:{local}}
  profileName(config.active)
  for (const [k,v] of Object.entries(config.hosts)) {
    profileName(k)
    config.hosts[k] = endpoint(v.host,v.port)
    if ((k==='local') !== (v.host===local.host)) throw Error('Invalid local profile')
  }
  if (!Object.hasOwn(config.hosts,config.active)) throw Error('Unknown active profile')
  return config
}

export async function selectProfile({profile,host,port},activate=true) {
  const config = await profiles()
  const name = profileName(profile ?? (host ? (String(host).split(':')[0]===local.host?'local':'wifi') : config.active))
  const existing = config.hosts[name]
  if (host || port!==undefined) {
    const next = endpoint(host ?? existing?.host,port)
    if ((name==='local') !== (next.host===local.host)) throw Error('Use local for loopback or a separate Wi-Fi profile')
    config.hosts[name]=next
  } else if (!existing) throw Error('Unknown profile. Provide the phone Wi-Fi address.')
  if (activate) config.active = name
  await atomic(settings,config)
  return {profile:name,...config.hosts[name]}
}
export async function listProfiles() {
  const c = await profiles()
  return Promise.all(Object.entries(c.hosts).map(async ([profile,v])=>({
    profile,...v,active:c.active===profile,paired:Boolean(await readJson(credentials(profile)))
  })))
}
export async function forget(name) {
  profileName(name)
  for (const suffix of ['', '.pending']) {
    await unlink(credentials(name)+suffix).catch(e=>{ if(e.code!=='ENOENT') throw e })
  }
}

// DNS-SD browse, using unicast responses to a service-specific multicast question.
// Answers are hints only. TLS still authenticates the selected server.
const service = '_renmotion._tcp.local'
function question(name,type) {
  const labels = name.split('.').flatMap(part=>[Buffer.from([Buffer.byteLength(part)]),Buffer.from(part)])
  const header = Buffer.alloc(12)
  header.writeUInt16BE(1,4)
  return Buffer.concat([header,...labels,Buffer.from([0,0,type,128,1])])
}
function dnsName(buf,start) {
  const parts=[]
  let p=start, end=0
  for(let i=0;i<48;i++) {
    if(p>=buf.length) throw Error('Bad record')
    const n=buf[p++]
    if (!n) return [parts.join('.').toLowerCase(),end||p]
    if ((n&192)===192) {
      if(!end) end=p+1
      p=buf.readUInt16BE(p-1)&16383
    } else {
      if(n>63 || p+n>buf.length) throw Error('Bad label')
      parts.push(buf.toString('utf8',p,p+n))
      p+=n
    }
  }
  throw Error('Too many DNS labels')
}
export function records(packet) {
  if(packet.length<12 || !((packet[2] & 128))) return []
  let at=12
  const count=packet.readUInt16BE(6)+packet.readUInt16BE(8)+packet.readUInt16BE(10)
  const rows=[]
  for(let i=0;i<packet.readUInt16BE(4);i++) at=dnsName(packet,at)[1]+4
  for(let i=0;i<Math.min(count,128);i++) {
    const [owner,start] = dnsName(packet,at)
    const type=packet.readUInt16BE(start), size=packet.readUInt16BE(start+8)
    const ttl=packet.readUInt32BE(start+4)
    const p=start+10
    at=p+size
    if (at>packet.length) throw Error('Short record')
    if(!ttl) continue
    if(type===12 && owner===service) {
      const [instance]=dnsName(packet,p)
      if(instance.endsWith('.'+service)) rows.push({instance})
    } else if(owner.endsWith('.'+service)) {
      if(type===33 && size>=7) rows.push({instance:owner,port:packet.readUInt16BE(p+4)})
      if(type===16) {
        for(let j=p;j<at;) {
          const length=packet[j++]
          if(j+length>at) break
          const field=packet.toString('ascii',j,j+length)
          if(/^id=[a-f0-9]{64}$/.test(field)) rows.push({instance:owner,id:field.slice(3)})
          j+=length
        }
      }
    }
  }
  return rows
}
export async function discover() {
  const found=new Map()
  const interfaces=Object.values(networkInterfaces()).flat().filter(n=>!n.internal && privateAddress(n.address))
  await Promise.all(interfaces.slice(0,8).map(n=>new Promise(resolve=>{
    const socket=createSocket('udp4')
    const stop=()=>{ clearTimeout(timer); try { socket.close() } catch {} resolve() }
    const timer=setTimeout(stop,2300)
    const send=(q)=>{ try { socket.send(q,5353,'224.0.0.251',()=>{}) } catch {} }
    socket.on('error',stop)
    socket.on('message',(data,peer)=>{
      if(!privateAddress(peer.address) || peer.port!==5353 || found.size>=64) return
      try {
        for(const row of records(data)) {
          const key=peer.address+'/'+row.instance
          const prior=found.get(key)
          if (!prior && /^[a-z0-9_ -]{1,63}\._renmotion\._tcp\.local$/.test(row.instance)) {
            send(question(row.instance,33))
            send(question(row.instance,16))
          }
          found.set(key,{...prior,...row,host:peer.address})
        }
      } catch { /* Ignore malformed datagrams. */ }
    })
    socket.bind(0,n.address,()=>{
      try { socket.setMulticastInterface(n.address); socket.setMulticastTTL(255) } catch {}
      send(question(service,12))
    })
  })))
  return [...found.values()].filter(x=>x.port>0)
}
