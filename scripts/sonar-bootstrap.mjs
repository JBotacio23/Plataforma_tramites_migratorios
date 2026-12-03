#!/usr/bin/env node
// Automatiza el primer arranque de SonarQube via API REST (idempotente):
//  1) espera a que el servidor este UP;
//  2) cambia la contrasenia inicial admin/admin por SONAR_ADMIN_NEW_PASSWORD (de .env);
//  3) crea el Quality Gate propio "Portal" y lo deja por defecto;
//  4) genera un token de analisis y lo guarda en SONAR_TOKEN dentro de .env (git-ignored).
// Uso: node scripts/sonar-bootstrap.mjs
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const raiz = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const rutaEnv = resolve(raiz, '.env');
if (!existsSync(rutaEnv)) {
  console.error('Falta .env: ejecute scripts/generar-env.sh (o .ps1) primero.');
  process.exit(1);
}

function leerEnv() {
  const env = {};
  for (const linea of readFileSync(rutaEnv, 'utf8').split(/\r?\n/)) {
    const m = /^([A-Z0-9_]+)=(.*)$/.exec(linea);
    if (m) env[m[1]] = m[2];
  }
  return env;
}

const env = leerEnv();
const base = (env.SONAR_HOST_URL || `http://localhost:${env.SONAR_PORT || 9000}`).replace(/\/$/, '');
const nuevaClave = env.SONAR_ADMIN_NEW_PASSWORD;
if (!nuevaClave || nuevaClave === 'CAMBIAR_ME') {
  console.error('SONAR_ADMIN_NEW_PASSWORD no esta definido en .env');
  process.exit(1);
}

const basic = (usuario, clave) => 'Basic ' + Buffer.from(`${usuario}:${clave}`).toString('base64');

async function api(metodo, ruta, auth, params = {}) {
  const url = new URL(base + ruta);
  const init = { method: metodo, headers: { Authorization: auth } };
  if (metodo === 'GET') {
    for (const [k, v] of Object.entries(params)) url.searchParams.set(k, v);
  } else {
    init.headers['Content-Type'] = 'application/x-www-form-urlencoded';
    init.body = new URLSearchParams(params).toString();
  }
  const r = await fetch(url, init);
  const texto = await r.text();
  let json = null;
  try { json = JSON.parse(texto); } catch { /* respuesta vacia o no JSON */ }
  return { status: r.status, json, texto };
}

async function esperarArranque() {
  const limite = Date.now() + 10 * 60 * 1000;
  process.stdout.write('Esperando a SonarQube');
  while (Date.now() < limite) {
    try {
      const r = await fetch(base + '/api/system/status');
      const j = await r.json();
      if (j.status === 'UP') { console.log(' ... UP'); return; }
    } catch { /* aun no escucha */ }
    process.stdout.write('.');
    await new Promise((res) => setTimeout(res, 5000));
  }
  console.error('\nSonarQube no llego a UP en 10 minutos.');
  process.exit(1);
}

async function validar(auth) {
  const r = await api('GET', '/api/authentication/validate', auth);
  return r.status === 200 && r.json?.valid === true;
}

await esperarArranque();

// 1) Contrasenia del administrador
let authAdmin = basic('admin', nuevaClave);
if (await validar(authAdmin)) {
  console.log('Admin: la contrasenia nueva ya estaba aplicada.');
} else if (await validar(basic('admin', 'admin'))) {
  const r = await api('POST', '/api/users/change_password', basic('admin', 'admin'),
    { login: 'admin', previousPassword: 'admin', password: nuevaClave });
  if (r.status >= 300) { console.error('No se pudo cambiar la contrasenia:', r.status, r.texto); process.exit(1); }
  console.log('Admin: contrasenia inicial reemplazada por SONAR_ADMIN_NEW_PASSWORD.');
} else {
  console.error('No se pudo autenticar como admin (ni con admin/admin ni con SONAR_ADMIN_NEW_PASSWORD).');
  process.exit(1);
}

// 2) Quality Gate "Portal"
const NOMBRE_GATE = 'Portal';
const existente = await api('GET', '/api/qualitygates/show', authAdmin, { name: NOMBRE_GATE });
if (existente.status === 200) {
  console.log(`Quality Gate "${NOMBRE_GATE}" ya existe; se conserva.`);
} else {
  const c = await api('POST', '/api/qualitygates/create', authAdmin, { name: NOMBRE_GATE });
  if (c.status >= 300) { console.error('No se pudo crear el gate:', c.status, c.texto); process.exit(1); }
  const metricas = await api('GET', '/api/metrics/search', authAdmin, { ps: 500 });
  const disponibles = new Set((metricas.json?.metrics ?? []).map((m) => m.key));
  // Plan 11.4: sin bloqueantes/criticos nuevos, cobertura nueva >= 70 %, duplicacion <= 3 %, Security Rating A.
  const condiciones = [
    { metric: 'new_coverage', op: 'LT', error: '70' },
    { metric: 'new_duplicated_lines_density', op: 'GT', error: '3' },
    { metric: 'new_security_rating', op: 'GT', error: '1' },
    { metric: 'new_reliability_rating', op: 'GT', error: '1' },
    { metric: 'new_blocker_violations', op: 'GT', error: '0' },
    { metric: 'new_critical_violations', op: 'GT', error: '0' },
    { metric: 'new_security_hotspots_reviewed', op: 'LT', error: '100' },
  ];
  for (const cond of condiciones) {
    if (!disponibles.has(cond.metric)) { console.log(`  (metrica ${cond.metric} no disponible en esta version; omitida)`); continue; }
    const r = await api('POST', '/api/qualitygates/create_condition', authAdmin, { gateName: NOMBRE_GATE, ...cond });
    console.log(`  condicion ${cond.metric} ${cond.op} ${cond.error}: ${r.status < 300 ? 'ok' : 'ERROR ' + r.texto}`);
  }
  console.log(`Quality Gate "${NOMBRE_GATE}" creado.`);
}
await api('POST', '/api/qualitygates/set_as_default', authAdmin, { name: NOMBRE_GATE });
console.log(`Quality Gate "${NOMBRE_GATE}" establecido como predeterminado.`);

// 3) Token de analisis
const tokenActual = env.SONAR_TOKEN;
if (tokenActual && await validar(basic(tokenActual, ''))) {
  console.log('SONAR_TOKEN de .env sigue siendo valido.');
} else {
  const nombreToken = 'analisis-local';
  await api('POST', '/api/user_tokens/revoke', authAdmin, { name: nombreToken });
  const r = await api('POST', '/api/user_tokens/generate', authAdmin,
    { name: nombreToken, type: 'GLOBAL_ANALYSIS_TOKEN' });
  if (r.status >= 300 || !r.json?.token) { console.error('No se pudo generar el token:', r.status, r.texto); process.exit(1); }
  const contenido = readFileSync(rutaEnv, 'utf8');
  const nuevo = /^SONAR_TOKEN=.*$/m.test(contenido)
    ? contenido.replace(/^SONAR_TOKEN=.*$/m, `SONAR_TOKEN=${r.json.token}`)
    : contenido.trimEnd() + `\nSONAR_TOKEN=${r.json.token}\n`;
  writeFileSync(rutaEnv, nuevo);
  console.log('Token generado y guardado en .env (SONAR_TOKEN).');
}
console.log('Listo. Analizar con: mvn -B verify sonar:sonar -Dsonar.host.url=%s -Dsonar.token=$SONAR_TOKEN', base);
