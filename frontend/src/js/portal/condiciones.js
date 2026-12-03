/**
 * Evaluador de condiciones del formulario (JSON-logic restringido, ADR-004 #1). Sin eval.
 * Hoja { campo, op, valor } con EQ NE IN NOT_IN GT GTE LT LTE CONTIENE VACIO NO_VACIO, o { todos }, { alguno }, { no }.
 * El servidor decide; el front lo reevalua solo para animar la transicion. Condicion mal formada = falsa.
 */

const vacio = (v) =>
  v === undefined || v === null || v === '' || (Array.isArray(v) && v.length === 0);

const texto = (v) => (typeof v === 'boolean' ? String(v) : String(v ?? ''));

/** Compara como numero si ambos lo son; si no, como texto (las fechas AAAA-MM-DD ordenan bien como texto). */
function comparar(a, b) {
  const x = Number(a);
  const y = Number(b);
  if (a !== '' && b !== '' && Number.isFinite(x) && Number.isFinite(y)) return x - y;
  return texto(a).localeCompare(texto(b));
}

const iguales = (a, b) => texto(a) === texto(b);

const OPERADORES = {
  EQ: (v, ref) => iguales(v, ref),
  NE: (v, ref) => !iguales(v, ref),
  IN: (v, ref) => Array.isArray(ref) && ref.some((r) => iguales(r, v)),
  NOT_IN: (v, ref) => Array.isArray(ref) && !ref.some((r) => iguales(r, v)),
  GT: (v, ref) => !vacio(v) && comparar(v, ref) > 0,
  GTE: (v, ref) => !vacio(v) && comparar(v, ref) >= 0,
  LT: (v, ref) => !vacio(v) && comparar(v, ref) < 0,
  LTE: (v, ref) => !vacio(v) && comparar(v, ref) <= 0,
  CONTIENE: (v, ref) =>
    Array.isArray(v) ? v.some((x) => iguales(x, ref)) : texto(v).includes(texto(ref)),
  VACIO: (v) => vacio(v),
  NO_VACIO: (v) => !vacio(v),
};

/**
 * @param {any} condicion
 * @param {Record<string, unknown>} datos valores por clave de campo
 * @returns {boolean}
 */
export function evaluar(condicion, datos) {
  if (!condicion || typeof condicion !== 'object') return false;
  if (Array.isArray(condicion.todos)) return condicion.todos.every((c) => evaluar(c, datos));
  if (Array.isArray(condicion.alguno)) return condicion.alguno.some((c) => evaluar(c, datos));
  if (condicion.no) return !evaluar(condicion.no, datos);
  const operador = OPERADORES[condicion.op];
  if (!operador || typeof condicion.campo !== 'string') return false;
  return operador(datos?.[condicion.campo], condicion.valor);
}

/** Claves de campo que mira una condicion (para saber cuando recalcular). */
export function camposDe(condicion, salida = new Set()) {
  if (!condicion || typeof condicion !== 'object') return salida;
  for (const c of [...(condicion.todos ?? []), ...(condicion.alguno ?? [])]) camposDe(c, salida);
  if (condicion.no) camposDe(condicion.no, salida);
  if (typeof condicion.campo === 'string') salida.add(condicion.campo);
  return salida;
}
