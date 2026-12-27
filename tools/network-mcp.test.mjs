import test from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { mkdtempSync, mkdirSync, rmSync, writeFileSync, readFileSync, existsSync } from 'node:fs'
import { join, dirname } from 'node:path'
import { tmpdir } from 'node:os'
import { fileURLToPath } from 'node:url'
import { endpoint, records, profileName } from './ren-motion-network.mjs'

test('Wi-Fi profile accepts only private IPv4 endpoints',()=>{
  for(const ip of ['192.168.1.10','172.19.5.4','10.1.1.5','127.0.0.1']) assert.equal(endpoint(ip).port,39581)
  for(const ip of ['0.0.0.0','169.254.169.254','192.168.00.5','8.8.8.8','example.com','127.0.0.2','192.168.1.5:0','10.0.0.1:65536'])
    assert.throws(()=>endpoint(ip))
  assert.deepEqual(endpoint('10.1.1.5:40123'),{host:'10.1.1.5',port:40123})
  assert.throws(()=>profileName('../local'))
  assert.throws(()=>profileName('constructor'))
})

test('bounded mDNS parser reads a compressed service record and rejects cycles',()=>{
  const host=Buffer.from('\x0fAbsentMotion-ab\x0a_renmotion\x04_tcp\x05local\x00','binary')
  const packet=Buffer.concat([Buffer.from('000084000000000200000000','hex'),host,
    Buffer.from('00210001000000780007000000009a9d00c00c0010000100000078004443','hex'),Buffer.from('id='+'a'.repeat(64))])
  const data=records(packet)
  assert.equal(data[0].port,39581)
  assert.equal(data[1].id,'a'.repeat(64))
  assert.throws(()=>records(Buffer.from('000084000000000100000000c00c','hex')))
})

test('standalone installer, profiles and MCP handshake in a home with spaces',t=>{
  const home=mkdtempSync(join(tmpdir(),'Ren Test '))
  t.after(()=>rmSync(home,{recursive:true,force:true}))
  const env={...process.env,HOME:home,USERPROFILE:home}
  delete env.REN_MOTION_PROFILE
  const install=fileURLToPath(new URL('install-mcp.mjs',import.meta.url))
  const run=(...args)=>spawnSync(process.execPath,[install,...args],{cwd:home,env,encoding:'utf8'})
  const deployed=run('--config','--host','192.168.1.4','--profile','studio')
  assert.equal(deployed.status,0,deployed.stderr)
  const cfg=JSON.parse(deployed.stdout).mcpServers.ren_motion
  const prefs=join(dirname(cfg.args[0]),'pair-studio.json')
  writeFileSync(prefs,JSON.stringify({pin:'p',token:'do not print'}))
  const list=run('--list')
  assert.ok(!list.stdout.includes('do not print'))
  assert.equal(JSON.parse(list.stdout).find(x=>x.active).host,'192.168.1.4')
  assert.equal(run('--profile','studio','--host','192.168.1.8').status,0)
  assert.equal(run('--update').status,0)
  assert.equal(JSON.parse(readFileSync(prefs)).pin,'p')
  const result=spawnSync(cfg.command,cfg.args,{cwd:home,env,encoding:'utf8',input:
    '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18"}}\n'+
    '{"jsonrpc":"2.0","id":2,"method":"tools/list"}\n'})
  assert.equal(result.status,0,result.stderr)
  const [init,tools]=result.stdout.trim().split('\n').map(line=>JSON.parse(line).result)
  assert.equal(init.serverInfo.version,'3.0.0')
  assert.equal(tools.tools.length,13)
  assert.equal(run('--unpair','studio').status,0)
  assert.equal(existsSync(prefs),false)
  assert.equal(run('--host','8.8.8.8').status,1)
  if(process.platform==='win32') {
    const bin=join(home,'bin')
    mkdirSync(bin)
    writeFileSync(join(bin,'codex.cmd'),'@echo %* > registration.txt\r\n')
    const reg=spawnSync(process.execPath,[install,'codex'],{env:{...env,PATH:bin},cwd:home,encoding:'utf8'})
    assert.equal(reg.status,0,reg.stderr)
    assert.ok(readFileSync(join(home,'registration.txt'),'utf8').includes('ren_motion'))
  }
})
