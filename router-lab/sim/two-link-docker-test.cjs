// FreeMesh 0.15: three seedless native nodes and two independent radio links.
// Both interfaces of the middle node are admitted from live route snapshots.
// This is a transport/lifecycle regression, not a Wi-Fi radio benchmark.
// No ports are published, no host routing/firewall changes are made.
const { execFile } = require('node:child_process');
const { promisify } = require('node:util');
const { generateKeyPairSync, randomBytes } = require('node:crypto');
const fs = require('node:fs');
const path = require('node:path');
const exec = promisify(execFile);
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
const image = 'rust@sha256:ee8a3230f0354f37138a93947f3e75893448215e160623e125340aa2da114b1d';
const volume = process.env.FREENET_MESH_TEST_VOLUME;
const wasm = process.env.FREENET_TEST_CONTRACT_WASM;
if (!volume || !wasm || !fs.existsSync(wasm)) throw Error('Set test volume and harmless contract WASM');
const run = 'fmesh-' + randomBytes(4).toString('hex');
const output = path.join(__dirname, '..', '..', '..', 'mesh-docker-results', run);
fs.mkdirSync(output, { recursive: true });
const networks = [], containers = [];
const wan = run + '-wan', mesh = run + '-radio';
const port = 31337, api = 7509;
const freshId = () => randomBytes(8).toString('hex');
let renewTimer = null, pendingRenew = Promise.resolve(), renewError = null;

async function docker(args, timeout = 30000) {
  const r = await exec('docker', ['--context', 'desktop-linux', ...args], {
    windowsHide: true, encoding: 'utf8', timeout, maxBuffer: 16 * 1024 * 1024,
  });
  return r.stdout.trim();
}
const inside = (node, args, timeout) => docker(['exec', node.name, ...args], timeout);
function identity(label, ip, radio) {
  const jwk = generateKeyPairSync('x25519').privateKey.export({ format: 'jwk' });
  return { name: `${run}-${label}`, label, ip, radio,
    key: Buffer.from(jwk.d, 'base64url').toString('hex'),
    pub: Buffer.from(jwk.x, 'base64url').toString('hex'), revision: 0 };
}
const a = identity('upstream', '172.30.184.10');
const b = identity('dual', '172.30.184.11', '172.30.185.11');
const c = identity('offline', '172.30.185.12', '172.30.185.12');

async function makeNetwork(name, subnet) {
  await docker(['network', 'create', '--internal', '--driver', 'bridge', '--subnet', subnet, name]);
  networks.push(name);
}
async function container(n, net) {
  await docker(['run', '-d', '--name', n.name, '--network', net, '--ip', n.ip,
    '--cap-drop', 'ALL', '--security-opt', 'no-new-privileges', '--cpus', '1', '--memory', '1500m',
    '--mount', `type=volume,source=${volume},target=/build,readonly`,
    '--mount', `type=bind,source=${wasm},target=/test-contract.wasm,readonly`,
    image, 'sleep', 'infinity']);
  containers.push(n);
  await inside(n, ['sh', '-c', 'mkdir -p /state/cfg /state/data /state/logs; umask 077; printf %s "$1" > /state/transport.hex', 'sh', n.key]);
}
async function publishRoutes(n, links = []) {
  const record = `fmesh1 ${++n.revision}\n` + links.map(([local, remote, other]) => `${local}:${port} ${remote}:${port} ${other.pub}\n`).join('');
  await inside(n, ['sh', '-c', 'umask 077; printf %s "$1" >/state/routes.tmp; mv -f /state/routes.tmp /state/routes', 'sh', record]);
}
async function activateRoutes(up = true, down = true) {
  const routes = () => Promise.all([
    publishRoutes(a, up ? [[a.ip, b.ip, b]] : []),
    publishRoutes(b, [...(up ? [[b.ip, a.ip, a]] : []), ...(down ? [[b.radio, c.radio, c]] : [])]),
    publishRoutes(c, down ? [[c.radio, b.radio, b]] : []),
  ]);
  await routes();
  renewTimer = setInterval(() => {
    // Serialize renewals, and drain one in flight before publishing removal.
    pendingRenew = pendingRenew.then(routes)
      .catch(err => { renewError = err; });
  }, 15000);
}
async function stopRenewal() {
  clearInterval(renewTimer); renewTimer = null;
  await pendingRenew;
  if (renewError) throw Error('Route lease renewal failed');
}
async function start(n, extra) {
  await docker(['exec', '-d', '-e', 'FREENET_LOCAL_MESH_ROUTES=/state/routes', n.name,
    'sh', '-c', 'echo $$ >/state/node.pid; exec "$@" >/state/node.log 2>&1', 'sh',
    '/build/bin/freenet', 'network', '--config-dir', '/state/cfg', '--data-dir', '/state/data',
    '--log-dir', '/state/logs', '--ws-api-address', '127.0.0.1', '--ws-api-port', String(api),
    '--network-address', '0.0.0.0', '--network-port', String(port), '--transport-keypair', '/state/transport.hex',
    '--skip-load-from-network', '--disable-auto-update', '--telemetry-enabled=false', '--otel-telemetry-enabled=false',
    '--min-number-of-connections', '1', '--max-number-of-connections', '3', '--total-bandwidth-limit', '262144',
    '--max-hosting-disk', '536870912', '--max-blocking-threads', '4', '--shutdown-drain-secs', '0', '--log-level', 'debug',
    ...extra]);
}
async function dashboard(n) {
  try { return await inside(n, ['curl', '-fsS', '--max-time', '2', `http://127.0.0.1:${api}/`]); }
  catch { return null; }
}
async function peers(n) {
  const page = await dashboard(n);
  return page === null ? -1 : (page.match(/class="peer-row"/g) || []).length;
}
async function until(check, reason, ms = 90000) {
  const deadline = Date.now() + ms;
  while (Date.now() < deadline) { if (await check()) return; await delay(750); }
  throw Error(reason);
}
async function processMarker(n) {
  return inside(n, ['sh', '-c', 'p=$(cat /state/node.pid); test -d /proc/$p; printf "%s " "$p"; awk "{print \\$22}" /proc/$p/stat']);
}
async function log(n) {
  // Noninteractive Freenet sends lifecycle events to its hourly main log,
  // not the child's stdout. Read only the generated main files in order;
  // include startup stderr but exclude duplicate error-log copies.
  return inside(n, ['sh', '-c', 'cat /state/node.log; find /state/logs -type f -name "freenet.[0-9]*.log" -print0 | sort -z | xargs -0 -r cat']);
}
function linkEvents(logText, peerIp) {
  const addr = `${peerIp}:${port}`;
  return logText.replace(/\x1b\[[0-9;]*m/g, '').split(/\r?\n/)
    .filter(line => line.includes(addr) && /CONN_TRACK.*INSERT|Removing connection from tracking map|Transport connection closed|connection_id.*(?:promot|replac)|Native connection.*(?:promot|replac)/i.test(line));
}
function requireSameLink(before, after) {
  if (!before.some(line => /CONN_TRACK.*INSERT/.test(line))) throw Error('No upstream connection ID captured; cannot prove continuity');
  if (JSON.stringify(before) !== JSON.stringify(after)) throw Error('Upstream transport lifecycle changed during local route churn');
}
async function fdev(n, args, timeout = 90000) {
  const cfg = '/state/fdev-' + freshId();
  await inside(n, ['mkdir', '-p', cfg]);
  return inside(n, ['/build/bin/fdev', '--config-dir', cfg, '--data-dir', cfg, '--log-dir', cfg, '-p', String(api), ...args], timeout);
}
async function freshContract(n = a) {
  const id = freshId(), params = `/state/params-${id}.bin`, state = `/state/state-${id}.json`;
  await inside(n, ['sh', '-c', 'printf %s "$1" | base64 -d >"$2"; printf "{}" >"$3"', 'sh', randomBytes(32).toString('base64'), params, state]);
  const result = await fdev(n, ['get-contract-id', '--code', '/test-contract.wasm', '--parameters', params]);
  const key = result.match(/(?<![1-9A-HJ-NP-Za-km-z])[1-9A-HJ-NP-Za-km-z]{43,44}(?![1-9A-HJ-NP-Za-km-z])/g)?.at(-1);
  if (!key) throw Error('No contract key');
  await fdev(n, ['publish', '--code', '/test-contract.wasm', '--parameters', params, '--timeout', '60', 'contract', '--state', state]);
  return key;
}
async function fetchContract(n, key, seconds = 60) {
  const file = '/state/result-' + freshId() + '.json';
  await fdev(n, ['execute', 'get', '--timeout', String(seconds), '-o', file, key], (seconds + 15) * 1000);
  if ((await inside(n, ['cat', file])).trim() !== '{}') throw Error('State mismatch');
}
async function negativeFetch(n, key) {
  try { await fetchContract(n, key, 5); }
  catch (err) {
    if (!(await dashboard(n))) throw Error('Negative fetch was not meaningful: node API failed');
    if (err.message === 'State mismatch') throw err;
    const detail = [err.stderr, err.stdout, err.message].filter(Boolean).join(' ');
    if (!/timeout|timed out|not found|not available|no (?:connected )?peers|not connected|no route|could not find|failed to get/i.test(detail))
      throw Error('Unexpected failure during the negative fetch; inspect the test output');
    console.log('PASS radio-isolated node could not fetch the fresh contract while its own API remained live.');
    return;
  }
  throw Error('Unexpected network retrieval while radio disconnected');
}

(async () => {
  await makeNetwork(wan, '172.30.184.0/24');
  await makeNetwork(mesh, '172.30.185.0/24');
  await container(a, wan); await container(b, wan); await container(c, mesh);
  await docker(['network', 'connect', '--ip', b.radio, mesh, b.name]);
  await publishRoutes(a); await publishRoutes(b); await publishRoutes(c);
  await start(a, ['--blocked-addresses', `${c.radio}:${port}`]);
  await start(b, []);
  const stale = 'stale test cache, intentionally not valid TOML';
  await inside(c, ['sh', '-c', 'printf %s "$1" >/state/cfg/gateways.toml', 'sh', stale]);
  await start(c, ['--blocked-addresses', `${a.ip}:${port}`]);
  await until(async () => await peers(a) === 0 && await peers(b) === 0 && await peers(c) === 0, 'Seedless nodes did not start with zero peers');
  if (await inside(c, ['cat', '/state/cfg/gateways.toml']) !== stale) throw Error('Seedless start modified saved gateway cache');
  console.log('PASS all three nodes started seedless and offline, without changing stale bootstrap cache.');
  const markers = await Promise.all([a,b,c].map(processMarker));
  async function sameProcesses() {
    if(JSON.stringify(await Promise.all([a,b,c].map(processMarker))) !== JSON.stringify(markers)) throw Error('Unexpected native process restart');
  }
  await activateRoutes();
  await until(async () => await peers(a) === 1 && await peers(b) === 2 && await peers(c) === 1, 'Live reciprocal route did not form');
  const middleSnapshot=await inside(b,['cat','/state/routes']);
  if(!middleSnapshot.includes(`${b.ip}:${port} ${a.ip}:${port}`)||!middleSnapshot.includes(`${b.radio}:${port} ${c.radio}:${port}`)) throw Error('Two distinct local addresses missing from route snapshot');
  console.log('PASS relay admitted two independently routed local interfaces on the same native UDP port.');
  await fetchContract(c, await freshContract());
  console.log('PASS fresh contract crossed both independent mesh links without an internet gateway.');
  await sameProcesses();
  const downInitial=linkEvents(await log(b),c.radio);
  requireSameLink(downInitial,downInitial);
  await stopRenewal();
  await activateRoutes(false,true);
  await until(async()=>await peers(a)===0&&await peers(b)===1&&await peers(c)===1,'Upstream removal did not preserve downstream',25000);
  // Do not remove A's only interface: an isolated container API still needs loopback.
  const downFresh=await freshContract(b);
  await fetchContract(c,downFresh);
  await negativeFetch(a,downFresh);
  requireSameLink(downInitial,linkEvents(await log(b),c.radio));
  await sameProcesses();
  console.log('PASS upstream route removed; original downstream connection ID and fresh contract transfers survived.');
  await stopRenewal();await activateRoutes();
  await until(async()=>await peers(a)===1&&await peers(b)===2&&await peers(c)===1,'Upstream route did not rejoin');
  await fetchContract(a,downFresh);
  requireSameLink(downInitial,linkEvents(await log(b),c.radio));
  const upInitial=linkEvents(await log(b),a.ip);
  requireSameLink(upInitial,upInitial);
  await stopRenewal();
  await activateRoutes(true,false);
  await until(async () => await peers(b) === 1 && await peers(c) === 0, 'Empty snapshot did not retire only the mesh connection', 25000);
  await docker(['network', 'disconnect', mesh, c.name]);
  const fresh = await freshContract();
  await fetchContract(b,fresh);
  await negativeFetch(c, fresh);
  await sameProcesses();
  requireSameLink(upInitial,linkEvents(await log(b),a.ip));
  console.log('PASS downstream disconnected; same upstream connection ID and fresh contract traffic survived.');
  await docker(['network', 'connect', '--ip', c.radio, mesh, c.name]);
  await stopRenewal();
  await activateRoutes();
  await until(async () => await peers(a) === 1 && await peers(b) === 2 && await peers(c) === 1, 'Mesh route did not rejoin');
  await fetchContract(c, fresh);
  await stopRenewal();
  await sameProcesses();
  requireSameLink(upInitial,linkEvents(await log(b),a.ip));
  console.log('PASS rejoined node fetched the previously unreachable fresh contract; original upstream connection unchanged.');
})().catch(err => {
  console.error('FAIL:', String(err.message).replace(/\b[0-9a-f]{64}\b/gi, '[test-key]').slice(0, 800));
  process.exitCode = 1;
}).finally(async () => {
  try { await stopRenewal(); } catch { process.exitCode = 1; }
  // Collect only generated test logs, then remove only our named fixtures.
  for (const n of containers) {
    try { fs.writeFileSync(path.join(output, n.label + '.log'), await log(n)); } catch {}
    try { await docker(['rm', '-f', n.name]); } catch (err) { console.error('Test container cleanup failed:', n.name); process.exitCode = 1; }
  }
  for (const net of networks.reverse()) {
    try { await docker(['network', 'rm', net]); } catch (err) { console.error('Test network cleanup failed:', net); process.exitCode = 1; }
  }
  console.log('Test logs:', output, '; unrelated containers untouched.');
});
