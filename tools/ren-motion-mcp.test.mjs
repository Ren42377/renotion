import test from 'node:test'
import assert from 'node:assert/strict'
import { once } from 'node:events'
import { spawn, execFileSync } from 'node:child_process'
import { createServer } from 'node:tls'
import { createServer as createRelay, connect } from 'node:net'
import { existsSync } from 'node:fs'
import { createHash } from 'node:crypto'
import { mkdtemp, mkdir, rm, writeFile, stat, readFile, symlink } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { createInterface } from 'node:readline'

test('MCP session, paired TLS transport, reply framing, PNG and asset boundaries', { timeout: 30000 }, async t => {
  const home = await mkdtemp(join(tmpdir(), 'ren-test-'))
  const root = join(home, 'assets')
  await mkdir(root)
  t.after(() => rm(home, { recursive: true, force: true }))
  const makeCert = () => execFileSync('openssl', ['req','-x509','-newkey','ec','-pkeyopt','ec_paramgen_curve:P-256',
    '-keyout','key.pem','-out','cert.pem','-nodes','-days','1','-subj','/CN=localhost'], { cwd: home, stdio:'ignore' })
  makeCert()
  const requests = []
  let decision = {pending:true}
  const output = Buffer.from('rendered frame')
  const checksum = createHash('sha256').update(output).digest('hex')
  let interrupt = true
  const server = createServer({
    cert: await readFile(join(home,'cert.pem')), key: await readFile(join(home,'key.pem')), minVersion:'TLSv1.3'
  }, socket => {
    let bytes = Buffer.alloc(0)
    socket.on('data', part => {
      bytes = Buffer.concat([bytes, part])
      if (bytes.length < 4 || bytes.length < 4 + bytes.readUInt32BE()) return
      const req = JSON.parse(bytes.subarray(4).toString())
      requests.push(req)
      const response = ({
        'expression.set':{result:{valid:true}}, 'openverse.authStatus':{result:{state:'signedOut'}},
        'layer.createBatch':{result:{ids:['1','2','3','4']}}, 'element.create':{result:{id:'demo'}},
        'pair.check':decision,
        'download.begin': {transferId:'tx',name:'frame.png',size:output.length,sha256:checksum},
        'transfer.resume':{result:{offset:req.args?.offset}},
        'download.chunk': req.args?.offset===4 && interrupt ? {error:'interrupted'} : {
          offset:req.args?.offset,next:req.args?.offset===0?4:output.length,
          data:output.subarray(req.args?.offset||0,req.args?.offset===0?4:undefined).toString('base64')},
        'session.close':{closed:true},
        pair: { pending:true, pairProtocol:3 }, status: { screen:'home' }, list:{ actions:{ 'project.create':'title', 'ui.gesture':'tap', 'settings.set':'key', 'workspace.mode':'old' } },
        preview: { png:'ZmFrZQ==', atMs:50 }, 'upload.begin':{ id:'f' },
        'upload.chunk':{ ok:true }, 'upload.finish':{ added:['123456789123456789'] }
      })[req.action] ?? { error:'Unknown action' }
      const body = Buffer.from(JSON.stringify(response))
      const header = Buffer.alloc(4)
      header.writeUInt32BE(body.length)
      socket.write(header.subarray(0, 2))
      socket.end(Buffer.concat([header.subarray(2), body]))
    })
  })
  server.listen(0, '127.0.0.1')
  await once(server, 'listening')
  t.after(() => server.close())
  // Accept TCP but hold the TLS handshake until the simulated Android process wakes.
  let frozen = false
  const relay = createRelay(client => {
    const resume = () => {
      const upstream = connect(server.address().port, '127.0.0.1')
      client.on('error', () => upstream.destroy())
      upstream.on('error', () => client.destroy())
      client.pipe(upstream).pipe(client)
    }
    if (!frozen) return resume()
    const file = join(home, frozen + '.log')
    const poll = setInterval(() => {
      if (!existsSync(file)) return
      clearInterval(poll)
      if (!client.destroyed) resume()
    }, 20)
    client.once('close', () => clearInterval(poll))
  })
  relay.listen(39581, '127.0.0.1')
  await once(relay, 'listening')
  t.after(() => relay.close())
  await mkdir(join(home, 'bin'))
  for (const tool of ['am', 'adb']) {
    await writeFile(join(home, 'bin', tool), '#!' + process.execPath + '\n' +
      'require("node:fs").appendFileSync(process.env.HOME + "/' + tool + '.log", JSON.stringify(process.argv.slice(2)) + "\\n")\n',
      { mode:0o700 })
  }
  const child = spawn(process.execPath, ['tools/ren-motion-mcp.mjs', root], {
    env:{ ...process.env, HOME:home, PREFIX:home, TERMUX_VERSION:'test', REN_MOTION_ADB_SERIAL:'127.0.0.1:12345' },
    stdio:['pipe','pipe','inherit']
  })
  t.after(() => child.kill())
  const lines = createInterface({ input:child.stdout })[Symbol.asyncIterator]()
  let id = 0
  async function send(method, params = {}) {
    child.stdin.write(JSON.stringify({ jsonrpc:'2.0', id:++id, method, params }) + '\n')
    const response = JSON.parse((await lines.next()).value)
    assert.equal(response.id, id)
    return response
  }
  const call = async (name, args = {}) => (await send('tools/call', { name, arguments:args })).result
  assert.equal((await send('initialize', { protocolVersion:'2025-06-18' })).result.protocolVersion, '2025-06-18')
  const tools = (await send('tools/list')).result.tools
  assert.equal(tools.length, 13)
  for(const name of ['ren_pair','ren_repair','ren_download','ren_connect','ren_disconnect','ren_devices','ren_discover'])
    assert.ok(tools.some(t=>t.name===name))
  assert.ok(!tools.some(t => t.name === 'ren_screen'))
  for (const action of ['workspace.mode','screen','ui.back','ui.gesture','settings.set','home.navigate','plugin.remove','timeline.play']) {
    assert.equal((await call('ren_call',{action})).isError, true)
  }
  assert.equal(requests.length,0)
  assert.equal((await call('ren_status')).isError, true)
  const pair = JSON.parse((await call('ren_pair')).content[0].text)
  const cert = execFileSync('openssl', ['x509','-in','cert.pem','-outform','DER'], { cwd:home })
  assert.equal(pair.verifyInApp, createHash('sha256').update(cert).update(requests[0].token).digest('hex').slice(0,10))
  const file = join(home,'.local/share/ren-motion-mcp/pair.json')
  assert.equal(existsSync(file), false)
  assert.equal((await call('ren_status')).isError,true)
  assert.equal(existsSync(file), false)
  decision={paired:true}
  assert.equal(JSON.parse((await call('ren_status')).content[0].text).screen, 'home')
  assert.equal((await stat(file)).mode & 0o777,0o600)
  assert.equal(requests.at(-1).token, requests[0].token)
  assert.equal(requests.at(-1).session, requests[0].session)
  assert.ok(!(await call('ren_devices')).content[0].text.includes(requests[0].token))
  const download=()=>call('ren_download',{fileId:'out'})
  assert.equal((await download()).isError,true)
  interrupt=false
  const completed=JSON.parse((await download()).content[0].text)
  assert.equal(completed.sha256,checksum)
  assert.deepEqual(await readFile(completed.path),output)
  assert.equal(requests.find(r=>r.action==='transfer.resume').args.offset,4)
  assert.equal((await download()).isError,true)
  assert.equal((await call('ren_download',{fileId:'out',name:'../escape'})).isError,true)
  assert.deepEqual(JSON.parse((await call('ren_actions')).content[0].text).actions, { 'project.create':'title' })
  // Two independent stdio processes use one device credential and distinct editors.
  const firstSession=requests.at(-1).session
  const sibling=spawn(process.execPath,['tools/ren-motion-mcp.mjs',root],{
    env:{...process.env,HOME:home,USERPROFILE:home},stdio:['pipe','pipe','inherit']
  })
  t.after(()=>sibling.kill())
  const replies=createInterface({input:sibling.stdout})[Symbol.asyncIterator]()
  sibling.stdin.write(JSON.stringify({jsonrpc:'2.0',id:1,method:'initialize',params:{clientInfo:{name:'Claude Code'}}})+'\n')
  assert.ok((await replies.next()).value)
  sibling.stdin.write(JSON.stringify({jsonrpc:'2.0',id:2,method:'tools/call',params:{name:'ren_status'}})+'\n')
  assert.ok(JSON.parse((await replies.next()).value).result.content.length)
  assert.equal(requests.at(-1).client,'Claude Code')
  assert.equal(requests.at(-1).token,requests[0].token)
  assert.notEqual(requests.at(-1).session,firstSession)
  sibling.stdin.end()
  const countBeforeManual = requests.length
  for (const kind of ['effect','tool']) {
    assert.equal((await call('ren_import',{path:join(root,'unused'),kind})).isError,true)
    assert.equal((await call('ren_call',{action:'upload.begin',args:{kind}})).isError,true)
  }
  assert.equal(requests.length,countBeforeManual)
  assert.equal((await call('ren_preview', { atMs:50 })).content[1].type, 'image')
  const expressionEdit = { projectId:'p1',revision:'v1',layerId:'9007199254740993',property:'transform.position',expression:'wiggle(2,15)' }
  assert.equal(JSON.parse((await call('ren_call',{action:'expression.set',args:expressionEdit})).content[0].text).result.valid,true)
  assert.deepEqual(requests.at(-1).args,expressionEdit)
  assert.equal(JSON.parse((await call('ren_call',{action:'openverse.authStatus'})).content[0].text).result.state,'signedOut')
  assert.equal((await call('ren_call', { action:'unknown' })).isError, true)
  assert.ok((await send('tools/call', { name:'ren_call', arguments:{ action:'pair' } })).error)
  await symlink(file, join(root, 'escape'))
  const before = requests.length
  assert.equal((await call('ren_import', { path:join(root,'escape') })).isError, true)
  assert.equal(requests.length, before)
  const media = join(root,'movie.webm')
  const bytes = Buffer.alloc(800000, 123)
  await writeFile(media, bytes)
  const upload = await call('ren_import', { path:media })
  assert.equal(JSON.parse(upload.content[0].text).added[0], '123456789123456789')
  const chunks = requests.filter(req => req.action === 'upload.chunk')
  assert.deepEqual(chunks.map(req => req.args.offset), [0, 768*1024])
  assert.ok(Buffer.concat(chunks.map(req => Buffer.from(req.args.data,'base64'))).equals(bytes))
  const cues = join(root, 'captions.srt')
  await writeFile(cues, '1\n00:00:00,000 --> 00:00:02,000\nHello')
  await call('ren_import', {path:cues, kind:'srt', options:{offsetMs:50}})
  assert.equal(requests.at(-3).args.kind, 'srt')
  assert.equal(requests.at(-1).args.options.offsetMs, 50)
  assert.equal(requests.at(-1).args.sha256,createHash('sha256').update(await readFile(cues)).digest('hex'))
  const spec = {shape:'star', x:100, y:150, layout:'radial', count:4, spacing:40, rotateCopies:true,
    colors:['#ffffff','#ff0000'], projectId:'abc', revision:'r1'}
  assert.equal(JSON.parse((await call('ren_generate', spec)).content[0].text).result.ids.length, 4)
  const batch = requests.at(-1).args
  assert.equal(batch.revision, 'r1')
  assert.deepEqual(batch.layers[0].patch.location, [100,110,0])
  assert.deepEqual(batch.layers[1].patch.location, [140,150,0])
  assert.equal(batch.layers[1].patch.rotation, 90)
  assert.equal(batch.layers[1].patch.color, '#ff0000')
  assert.match(batch.layers[0].d, /^M0 -50 L.* Z$/)
  await call('ren_generate', {...spec,layout:'grid',libraryTitle:'Stars',columns:2})
  assert.equal(requests.at(-1).action, 'element.create')
  assert.deepEqual(requests.at(-1).args.layers[3].patch.location, [120,170,0])
  const previous = requests.length
  assert.equal((await call('ren_generate', {...spec,count:501})).isError, true)
  assert.equal(requests.length, previous)
  assert.equal(await stat(join(home, 'am.log')).catch(() => null), null)
  assert.equal(await stat(join(home, 'adb.log')).catch(() => null), null)
  frozen = 'am'
  const edit = await call('ren_generate', spec)
  assert.equal(JSON.parse(edit.content[0].text).result.ids.length, 4)
  assert.equal(requests.length, previous + 1, 'an edit is only sent once after wake')
  const digest = createHash('sha256').update(requests[0].token).digest('hex')
  const tag = createHash('sha256').update('ren-motion:wake:v1:' + digest).digest('hex').slice(0,32)
  const args = await readFile(join(home, 'am.log'), 'utf8')
  assert.deepEqual(JSON.parse(args), ['broadcast', '--receiver-registered-only', '--receiver-foreground',
    '-p', 'com.ren42377.renotion', '-a', 'app.absentmotion.mcp.WAKE_' + tag])
  assert.ok(!args.includes(requests[0].token) && !args.includes(digest))
  assert.equal(await stat(join(home, 'adb.log')).catch(() => null), null)
  frozen = 'adb'
  assert.equal(JSON.parse((await call('ren_status')).content[0].text).screen, 'home')
  assert.deepEqual(JSON.parse(await readFile(join(home, 'adb.log'), 'utf8')),
    ['-s','127.0.0.1:12345','shell','dumpsys','-t','3','activity','service',
      'com.ren42377.renotion/app.absentmotion.mcp.McpService'])
  assert.equal(requests.length, previous + 2)
  frozen = false
  const saved = await readFile(file,'utf8')
  decision={error:'pair_required'}
  await call('ren_repair')
  assert.equal(JSON.parse((await call('ren_status')).content[0].text).screen,'home')
  assert.equal(await readFile(file,'utf8'),saved)
  assert.equal((await call('ren_disconnect')).isError,undefined)
  assert.equal((await call('ren_status')).isError,true)
  await call('ren_connect',{profile:'local'})
  assert.equal(JSON.parse((await call('ren_status')).content[0].text).screen,'home')
  assert.notEqual(requests.at(-1).session,requests[0].session)
  const count = requests.length
  makeCert()
  server.setSecureContext({ key:await readFile(join(home, 'key.pem')), cert:await readFile(join(home, 'cert.pem')) })
  assert.equal((await call('ren_status')).isError, true)
  assert.equal(requests.length, count, 'credentials must not be sent when the certificate changes')
})
