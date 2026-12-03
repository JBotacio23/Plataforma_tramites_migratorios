/**
 * Escape HTML de texto no confiable. Leccion del legacy: nunca insertar datos con innerHTML sin escapar.
 * @param {unknown} valor
 * @returns {string}
 */
export function escaparHtml(valor) {
  return String(valor ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

/**
 * Plantilla etiquetada: html`<p>${dato}</p>` escapa automaticamente cada valor interpolado.
 * @param {TemplateStringsArray} cadenas
 * @param {...unknown} valores
 * @returns {string}
 */
export function html(cadenas, ...valores) {
  return cadenas.reduce(
    (acc, cadena, i) => acc + cadena + (i < valores.length ? escaparHtml(valores[i]) : ''),
    '',
  );
}

/** Fragmento de HTML ya seguro: solo se crea con `h` (valores escapados) o `estatico` (literales del codigo). */
export class Fragmento {
  /** @param {string} texto */
  constructor(texto) {
    this.texto = texto;
  }

  toString() {
    return this.texto;
  }
}

function unir(valor) {
  if (valor instanceof Fragmento) return valor.texto;
  if (Array.isArray(valor)) return valor.map(unir).join('');
  if (valor === null || valor === undefined || valor === false) return '';
  return escaparHtml(valor);
}

/**
 * Como `html`, pero devuelve un Fragmento componible: los Fragmentos anidados no se vuelven a escapar,
 * todo lo demas (datos, cadenas) si. Es la unica via admitida para montar HTML en el DOM (`montar`).
 * @param {TemplateStringsArray} cadenas
 * @param {...unknown} valores
 * @returns {Fragmento}
 */
export function h(cadenas, ...valores) {
  return new Fragmento(
    cadenas.reduce(
      (acc, cadena, i) => acc + cadena + (i < valores.length ? unir(valores[i]) : ''),
      '',
    ),
  );
}

/**
 * Marca como seguro un literal definido en el codigo fuente (nunca datos de usuario ni de la API).
 * @param {string} literal
 * @returns {Fragmento}
 */
export function estatico(literal) {
  return new Fragmento(literal);
}

/**
 * Monta un Fragmento en un elemento. Unico punto del front que escribe innerHTML (regla de lint).
 * @param {Element} elemento
 * @param {Fragmento} fragmento
 */
export function montar(elemento, fragmento) {
  if (!(fragmento instanceof Fragmento)) {
    throw new TypeError('montar() solo acepta Fragmentos creados con h`` o estatico()');
  }
  elemento.innerHTML = fragmento.texto;
}

/**
 * Crea un DocumentFragment a partir de un Fragmento.
 * @param {Fragmento} fragmento
 * @returns {DocumentFragment}
 */
export function nodos(fragmento) {
  const plantilla = document.createElement('template');
  montar(plantilla, fragmento);
  return plantilla.content;
}
