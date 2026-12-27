import { spawnSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import {
  accessSync, constants, copyFileSync, lstatSync, mkdirSync, readFileSync,
  realpathSync, renameSync, rmSync, symlinkSync, writeFileSync
} from 'node:fs'
import { homedir } from 'node:os'
import { discover, endpoint, forget, listProfiles, profileName, profiles, selectProfile } from './ren-motion-network.mjs'
import { delimiter, dirname, join } from 'node:path'

const home = homedir()
const server = join(home, '.local/share/ren-motion-mcp/server.mjs')
const assets = join(home, 'ren-motion-assets')
const skill = join(home, '.agents/skills/ren-motion')
const claudeSkill = join(home, '.claude/skills/ren-motion')
const name = 'ren_motion'
const commands = new Map([
  ['agy', ['mcp', 'add', name, '--']],
  ['claude', ['mcp', 'add', '--scope', 'user', '--transport', 'stdio', name, '--']],
  ['codex', ['mcp', 'add', name, '--']],
  ['gemini', ['mcp', 'add', '--scope', 'user', name]],
  ['opencode', ['mcp', 'add', name, '--global', '--']]
])

function executable(cli) {
  for (const dir of (process.env.PATH ?? '').split(delimiter).filter(Boolean)) {
    for (const suffix of process.platform==='win32' ? ['.exe','.cmd','.bat','.com'] : ['']) {
      const candidate = join(dir, cli+suffix)
      try {
        accessSync(candidate, constants.X_OK)
        return candidate
      } catch { /* Try the next PATH entry. */ }
    }
  }
  throw Error('Perintah ' + cli + ' tidak ditemukan di PATH. Pilih CLI yang tersedia atau gunakan --config.')
}

// Keep the paired TLS identity and the user's assets outside the checkout.
function deploy(file, content) {
  mkdirSync(dirname(file), { recursive: true, mode: 0o700 })
  const prior = lstatSync(file, { throwIfNoEntry: false })
  if (prior) {
    if (!prior.isFile()) throw Error('Tujuan bukan file biasa ' + file)
    if (readFileSync(file).equals(content)) return
    const backup = file + '.' + randomUUID() + '.bak'
    copyFileSync(file, backup, constants.COPYFILE_EXCL)
    console.error('Versi sebelumnya disimpan di ' + backup)
  }
  const temp = file + '.' + randomUUID() + '.tmp'
  try {
    writeFileSync(temp, content, { flag: 'wx', mode: 0o600 })
    renameSync(temp, file)
  } finally {
    rmSync(temp, { force: true })
  }
}

function register(bin,args) {
  if (process.platform==='win32' && /\.(cmd|bat)$/i.test(bin)) {
    // Only fixed CLI arguments and paths from the local runtime are used here.
    const line=[bin,...args].map(v=>{
      if (/["%!\r\n]/.test(v)) throw Error('Jalur ini memerlukan konfigurasi manual melalui --config')
      return '"'+v+'"'
    }).join(' ')
    return spawnSync(process.env.ComSpec||'cmd.exe',['/d','/s','/c','"'+line+'"'],{windowsVerbatimArguments:true,stdio:'inherit'})
  }
  return spawnSync(bin,args,{stdio:'inherit'})
}

async function install(args) {
  if (!args.length || args.includes('--help')) {
    console.log('node tools/install-mcp.mjs <'+[...commands.keys()].join('|')+'> [klien lain] [--host IP] [--port 39581] [--profile nama]')
    console.log('--discover | --list | --unpair [nama] | --config | --update')
    return
  }
  const options={}
  const flags=new Set()
  const targets=[]
  for (let i=0;i<args.length;i++) {
    const a=args[i]
    if (['--host','--port','--profile'].includes(a)) {
      if (!args[i+1]||args[i+1].startsWith('--')) throw Error('Nilai wajib untuk '+a)
      options[a.slice(2)]=args[++i]
    } else if (a==='--unpair') {
      flags.add(a)
      if (args[i+1]&&!args[i+1].startsWith('--')) options.profile=args[++i]
    } else if (['--list','--discover','--config','--update'].includes(a)) flags.add(a)
    else if(!targets.includes(a)) targets.push(a)
  }
  if (flags.size>1 || (targets.length && flags.size)) throw Error('Pilih satu operasi konfigurasi.')
  if (flags.has('--list')) return console.log(JSON.stringify(await listProfiles(),null,2))
  if (flags.has('--discover')) return console.log(JSON.stringify(await discover(),null,2))
  if (flags.has('--unpair')) {
    const name=profileName(options.profile || (await profiles()).active)
    await forget(name)
    return console.log('Identitas lokal '+name+' dilupakan. Cabut akses perangkat di HP bila perlu.')
  }
  if(options.host) endpoint(options.host,options.port)
  if(options.profile) profileName(options.profile)
  const clients = targets.map(cli => {
    if (!commands.has(cli)) throw Error('Harness tidak dikenal. Pilih ' + [...commands.keys()].join(', '))
    return { cli, bin: executable(cli) }
  })
  const connector = readFileSync(new URL('./ren-motion-mcp.mjs', import.meta.url))
  const instructions = readFileSync(new URL('../skills/ren-motion/SKILL.md', import.meta.url))
  const link = targets.includes('claude') && !lstatSync(claudeSkill, { throwIfNoEntry: false })
  if (targets.includes('claude') && !link && realpathSync(claudeSkill) !== realpathSync(skill)) {
    throw Error('Skill Claude yang sudah ada dipertahankan di ' + claudeSkill + '. Periksa lokasi tersebut dulu.')
  }
  if(Object.keys(options).length) await selectProfile(options)
  deploy(join(dirname(server),'ren-motion-network.mjs'),readFileSync(new URL('./ren-motion-network.mjs',import.meta.url)))
  deploy(server, connector)
  deploy(join(skill, 'SKILL.md'), instructions)
  mkdirSync(assets, { recursive: true, mode: 0o700 })
  if (link) {
    mkdirSync(dirname(claudeSkill), { recursive: true, mode: 0o700 })
    symlinkSync(skill, claudeSkill, process.platform==='win32'?'junction':'dir')
  }
  if (flags.has('--config')) return console.log(JSON.stringify({mcpServers:{ren_motion:{command:process.execPath,args:[server,assets]}}},null,2))
  console.log('Konektor dan skill ren-motion siap. Profil '+(await profiles()).active)
  for (const { cli, bin } of clients) {
    const result = register(bin, [...commands.get(cli), process.execPath, server, assets])
    if (result.error) throw result.error
    if (result.status !== 0) {
      console.error('Gagal mendaftarkan MCP di ' + cli + '. Jika sudah terdaftar, gunakan --update.')
      process.exitCode = 1
    } else console.log('MCP ren_motion terdaftar di ' + cli + '.')
  }
  console.log('Di HP buka MCP → Aktifkan server. Untuk klien baru pilih Pasangkan perangkat, jalankan ren_pair, cocokkan kode, lalu panggil ren_status.')
}

try {
  await install(process.argv.slice(2))
} catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
