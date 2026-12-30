import test from 'node:test'
import assert from 'node:assert/strict'
import { spawnSync } from 'node:child_process'
import { existsSync, mkdirSync, mkdtempSync, readFileSync, readdirSync, realpathSync, rmSync, statSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { fileURLToPath } from 'node:url'

const script = fileURLToPath(new URL('./install-mcp.mjs', import.meta.url))
const connector = readFileSync(new URL('./ren-motion-mcp.mjs', import.meta.url))
const skill = readFileSync(new URL('../skills/ren-motion/SKILL.md', import.meta.url))

function sandbox(t) {
  const home = mkdtempSync(join(tmpdir(), 'ren motion '))
  t.after(() => rmSync(home, { recursive: true, force: true }))
  const bin = join(home, 'bin')
  mkdirSync(bin)
  const mock = (name, exit = 0) => writeFileSync(join(bin, name),
    '#!' + process.execPath + '\n' +
    'require("node:fs").appendFileSync("registrations", JSON.stringify(process.argv.slice(2)) + "\\n")\n' +
    'process.exit(' + exit + ')\n', { mode: 0o700 })
  const run = (...args) => spawnSync(process.execPath, [script, ...args], {
    cwd: home, env: { HOME: home, PATH: bin }, encoding: 'utf8'
  })
  return { home, run, mock, server: join(home, '.local/share/ren-motion-mcp/server.mjs'),
    dir: join(home, '.agents/skills/ren-motion'), assets: join(home, 'ren-motion-assets') }
}

test('install the same connector and skill across harnesses with user-scoped registration', t => {
  const { home, run, mock, server, dir, assets } = sandbox(t)
  const targets = ['agy', 'claude', 'codex', 'gemini', 'opencode']
  for (const target of targets) mock(target)
  const result = run(...targets, 'agy')
  assert.equal(result.status, 0, result.stderr)
  assert.deepEqual(readFileSync(server), connector)
  assert.deepEqual(readFileSync(join(dir, 'SKILL.md')), skill)
  assert.match(skill.toString(), /^---\nname: ren-motion\n/)
  assert.equal(realpathSync(join(home, '.claude/skills/ren-motion')), dir)
  assert.ok(statSync(assets).isDirectory())
  assert.equal(statSync(server).mode & 0o777, 0o600)
  const registration = readFileSync(join(home, 'registrations'), 'utf8').trim().split('\n').map(line => JSON.parse(line))
  const stdio = [process.execPath, server, assets]
  assert.deepEqual(registration, [
    ['mcp', 'add', 'ren_motion', '--', ...stdio],
    ['mcp', 'add', '--scope', 'user', '--transport', 'stdio', 'ren_motion', '--', ...stdio],
    ['mcp', 'add', 'ren_motion', '--', ...stdio],
    ['mcp', 'add', '--scope', 'user', 'ren_motion', ...stdio],
    ['mcp', 'add', 'ren_motion', '--global', '--', ...stdio]
  ])
})

test('update preserves pairing, assets, and backups without calling any CLI', t => {
  const { home, run, server, dir, assets } = sandbox(t)
  const files = join(home, '.local/share/ren-motion-mcp')
  mkdirSync(files, { recursive: true })
  mkdirSync(assets)
  writeFileSync(join(files, 'pair.json'), 'existing pairing')
  writeFileSync(join(assets, 'sample.srt'), 'existing captions')
  writeFileSync(server, 'previous connector')
  for (let i = 0; i < 2; i++) {
    const result = run('--update')
    assert.equal(result.status, 0, result.stderr)
    assert.ok(!result.stdout.includes('existing pairing'))
  }
  assert.deepEqual(readFileSync(server), connector)
  assert.deepEqual(readFileSync(join(dir, 'SKILL.md')), skill)
  assert.equal(readFileSync(join(files, 'pair.json'), 'utf8'), 'existing pairing')
  assert.equal(readFileSync(join(assets, 'sample.srt'), 'utf8'), 'existing captions')
  const backups = readdirSync(files).filter(f => f.endsWith('.bak'))
  assert.equal(backups.length, 1)
  assert.equal(readFileSync(join(files, backups[0]), 'utf8'), 'previous connector')
  assert.ok(!existsSync(join(home, 'registrations')))
})

test('refuse unknown or missing clients before writing, propagate CLI errors', t => {
  const { run, mock, server } = sandbox(t)
  mock('agy', 1)
  assert.equal(run('unknown').status, 1)
  assert.equal(run('agy', 'claude').status, 1)
  assert.ok(!existsSync(server))
  assert.equal(run('agy').status, 1)
})
