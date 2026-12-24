import { spawnSync } from 'node:child_process'
import { randomUUID } from 'node:crypto'
import {
  accessSync, constants, copyFileSync, lstatSync, mkdirSync, readFileSync,
  realpathSync, renameSync, rmSync, symlinkSync, writeFileSync
} from 'node:fs'
import { homedir } from 'node:os'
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
    const candidate = join(dir, cli)
    try {
      accessSync(candidate, constants.X_OK)
      return candidate
    } catch { /* Try the next PATH entry. */ }
  }
  throw Error('Perintah ' + cli + ' tidak ditemukan di PATH. Jalankan dari Termux yang memiliki CLI tersebut.')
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
    console.log('Versi sebelumnya disimpan di ' + backup)
  }
  const temp = file + '.' + randomUUID() + '.tmp'
  try {
    writeFileSync(temp, content, { flag: 'wx', mode: 0o600 })
    renameSync(temp, file)
  } finally {
    rmSync(temp, { force: true })
  }
}

function install(args) {
  if (!args.length || args.includes('--help')) {
    console.log('node tools/install-mcp.mjs <' + [...commands.keys()].join('|') + '> [harness lain]')
    console.log('node tools/install-mcp.mjs --update   Perbarui konektor dan skill tanpa mendaftarkan ulang MCP.')
    return
  }
  const update = args.length === 1 && args[0] === '--update'
  const targets = update ? [] : [...new Set(args)]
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
  deploy(server, connector)
  deploy(join(skill, 'SKILL.md'), instructions)
  mkdirSync(assets, { recursive: true, mode: 0o700 })
  if (link) {
    mkdirSync(dirname(claudeSkill), { recursive: true, mode: 0o700 })
    symlinkSync(skill, claudeSkill, 'dir')
  }
  console.log('Konektor dan skill ren-motion siap.')
  for (const { cli, bin } of clients) {
    const result = spawnSync(bin, [...commands.get(cli), process.execPath, server, assets], { stdio: 'inherit' })
    if (result.error) throw result.error
    if (result.status !== 0) {
      console.error('Gagal mendaftarkan MCP di ' + cli + '. Jika sudah terdaftar, gunakan --update.')
      process.exitCode = 1
    } else console.log('MCP ren_motion terdaftar di ' + cli + '.')
  }
  console.log('Aktifkan MCP di AbsentMotion, buka ulang sesi AI, lalu minta AI memanggil ren_status.')
}

try {
  install(process.argv.slice(2))
} catch (error) {
  console.error(error.message)
  process.exitCode = 1
}
