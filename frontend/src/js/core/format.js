const LOCALE = 'es-PA';

const PLURAL = new Intl.PluralRules('es');

/**
 * Cantidad con su sustantivo en singular o plural: contar(1, 'cliente', 'clientes') → «1 cliente».
 * @param {number} n @param {string} uno @param {string} varios
 */
export function contar(n, uno, varios) {
  return `${formatearEntero(n)} ${PLURAL.select(n) === 'one' ? uno : varios}`;
}

/** @param {number} n */
export function formatearEntero(n) {
  return new Intl.NumberFormat(LOCALE, { maximumFractionDigits: 0 }).format(n);
}

/** @param {string|Date|null|undefined} valor fecha ISO (AAAA-MM-DD) o Date */
export function formatearFecha(valor) {
  if (!valor) return '—';
  const fecha = typeof valor === 'string' ? new Date(`${valor.slice(0, 10)}T12:00:00`) : valor;
  if (Number.isNaN(fecha.getTime())) return '—';
  return new Intl.DateTimeFormat(LOCALE, {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
  }).format(fecha);
}

/**
 * Iniciales (max. 2) de un nombre: primer y ultimo termino. Los usuarios de
 * demostracion terminan en "Demo"; esa palabra se ignora (Abogado Uno Demo -> AU).
 * @param {string} nombre
 */
export function iniciales(nombre) {
  const partes = String(nombre ?? '')
    .replace(/\([^)]*\)/g, ' ')
    .trim()
    .split(/\s+/)
    .filter(Boolean);
  if (partes.length > 2 && /^demo$/i.test(partes[partes.length - 1])) partes.pop();
  else if (partes.length === 2 && /^demo$/i.test(partes[1])) partes.pop();
  if (partes.length === 0) return '?';
  const a = partes[0][0];
  const b = partes.length > 1 ? partes[partes.length - 1][0] : '';
  return (a + b).toUpperCase();
}

/**
 * Recorta un texto largo anadiendo una elipsis.
 * @param {string} texto
 * @param {number} max
 */
export function truncar(texto, max) {
  const t = String(texto ?? '');
  return t.length <= max ? t : `${t.slice(0, Math.max(0, max - 1)).trimEnd()}…`;
}

/** @param {string|Date|null|undefined} valor instante ISO-8601 */
export function formatearFechaHora(valor) {
  if (!valor) return '—';
  const fecha = valor instanceof Date ? valor : new Date(valor);
  if (Number.isNaN(fecha.getTime())) return '—';
  return new Intl.DateTimeFormat(LOCALE, {
    day: '2-digit',
    month: 'short',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone: 'America/Panama',
  }).format(fecha);
}

/** Hora (HH:mm) de un instante UTC expresada en America/Panama. */
export function formatearHoraPanama(valor) {
  if (!valor) return '—';
  const fecha = valor instanceof Date ? valor : new Date(valor);
  if (Number.isNaN(fecha.getTime())) return '—';
  return new Intl.DateTimeFormat(LOCALE, {
    hour: '2-digit',
    minute: '2-digit',
    hour12: false,
    timeZone: 'America/Panama',
  }).format(fecha);
}

/** Fecha larga con hora de Panama: «mar, 3 nov 2026 · 09:30». */
export function formatearCita(valor) {
  if (!valor) return '—';
  const fecha = valor instanceof Date ? valor : new Date(valor);
  if (Number.isNaN(fecha.getTime())) return '—';
  const dia = new Intl.DateTimeFormat(LOCALE, {
    weekday: 'short',
    day: 'numeric',
    month: 'short',
    year: 'numeric',
    timeZone: 'America/Panama',
  }).format(fecha);
  return dia + ' · ' + formatearHoraPanama(fecha);
}

/** Dia AAAA-MM-DD de un instante, en America/Panama. */
export function diaPanama(valor) {
  const fecha = valor instanceof Date ? valor : new Date(valor);
  if (Number.isNaN(fecha.getTime())) return '';
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: 'America/Panama',
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(fecha);
}

/**
 * Tiempo transcurrido legible ("hace 5 min"). `ahora` se inyecta para poder probarlo.
 * @param {string|Date|null|undefined} valor
 * @param {number} [ahora]
 */
export function haceCuanto(valor, ahora = Date.now()) {
  if (!valor) return 'Nunca';
  const t = (valor instanceof Date ? valor : new Date(valor)).getTime();
  if (Number.isNaN(t)) return '—';
  const s = Math.round((ahora - t) / 1000);
  if (s < 45) return 'Ahora mismo';
  if (s < 3600) return `Hace ${Math.max(1, Math.round(s / 60))} min`;
  if (s < 86400) return `Hace ${Math.round(s / 3600)} h`;
  if (s < 86400 * 14) return `Hace ${Math.round(s / 86400)} d`;
  return formatearFechaHora(valor);
}

/** Tamano legible de un archivo ("1,2 MB"). */
export function formatearBytes(bytes) {
  const n = Number(bytes);
  if (!Number.isFinite(n) || n < 0) return '—';
  if (n < 1024) return `${n} B`;
  const unidades = ['KB', 'MB', 'GB'];
  let valor = n / 1024;
  let i = 0;
  while (valor >= 1024 && i < unidades.length - 1) {
    valor /= 1024;
    i += 1;
  }
  const decimales = valor < 10 ? 1 : 0;
  return `${new Intl.NumberFormat(LOCALE, { maximumFractionDigits: decimales }).format(valor)} ${unidades[i]}`;
}
