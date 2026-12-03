/**
 * Zona de subida de archivos (FileDrop): arrastrar y soltar, selector (y camara en tactil), limites visibles antes de subir,
 * barra de progreso real (XMLHttpRequest.upload) y resultado explicito: Disponible, En cuarentena o Rechazado.
 * El servidor decide el tipo por contenido y calcula la huella; aqui solo se evita enviar lo evidentemente invalido.
 */
import { ApiError } from '../core/api.js';
import { formatearBytes } from '../core/format.js';
import { h, montar } from '../core/html.js';
import { icono } from '../core/iconos.js';

/** Texto de limites ("PDF, Imagen JPEG o Imagen PNG · hasta 10 MB"). */
export function textoLimites(limites) {
  if (!limites) return 'PDF, JPEG o PNG';
  const tipos = limites.tipos.map((t) => t.etiqueta);
  const lista =
    tipos.length > 1 ? `${tipos.slice(0, -1).join(', ')} o ${tipos.at(-1)}` : (tipos[0] ?? '');
  return `${lista} · hasta ${limites.maxMegabytes} MB`;
}

const aceptar = (limites) =>
  limites ? limites.tipos.map((t) => t.mime).join(',') : 'application/pdf,image/jpeg,image/png';

/** Error evidente antes de enviar (tamano, vacio o tipo); null si parece valido. */
export function problemaDeArchivo(archivo, limites) {
  if (archivo.size === 0) return 'El archivo está vacío.';
  if (limites && archivo.size > limites.maxBytes) {
    return `Pesa ${formatearBytes(archivo.size)} y el máximo es ${limites.maxMegabytes} MB.`;
  }
  if (limites && archivo.type && !limites.tipos.some((t) => t.mime === archivo.type)) {
    return `Solo se admiten ${limites.tipos.map((t) => t.etiqueta).join(', ')}.`;
  }
  return null;
}

/**
 * Marcado de la zona. Despues de montarlo, `iniciarSubida` le da vida.
 * @param {{ id: string, titulo?: string, limites?: any, vigencia?: boolean, compacta?: boolean }} o
 */
export function zonaSubida({
  id,
  titulo = 'Arrastra un archivo aquí',
  limites,
  vigencia = false,
  compacta = false,
}) {
  return h`<div class="subida ${compacta ? 'subida--compacta' : ''}" data-subida data-estado="reposo" data-vigencia="${String(vigencia)}">
    <label class="filedrop" for="${id}">
      <span class="filedrop__ico">${icono('upload')}</span>
      <strong>${titulo}</strong>
      <span class="filedrop__sub">o <u>elige un archivo</u> de tu equipo</span>
      <span class="filedrop__lim">${textoLimites(limites)}</span>
      <input id="${id}" type="file" accept="${aceptar(limites)}" data-archivo />
    </label>
    <label class="btn btn--secondary btn--sm subida__camara" for="${id}-cam">${icono('camera', 'i--sm')}Tomar foto<input id="${id}-cam" type="file" accept="image/jpeg,image/png" capture="environment" data-archivo hidden /></label>
    <div class="subida__ficha" data-ficha hidden></div>
    <div class="subida__progreso" data-progreso hidden></div>
    <div class="subida__resultado" data-resultado aria-live="polite"></div>
  </div>`;
}

function fichaDe(archivo, vigencia) {
  return h`<div class="subida__archivo">
      <span class="orb orb--sm">${icono('doc', 'i--sm')}</span>
      <span class="subida__nombre"><strong>${archivo.name}</strong><small>${formatearBytes(archivo.size)} · ${archivo.type || 'tipo sin declarar'}</small></span>
      <button class="btn-icon" type="button" data-quitar aria-label="Quitar archivo">${icono('x')}</button>
    </div>
    <div class="subida__fechas">
      <div class="field"><label class="field__label" for="sb-emitido">Emitido el <span class="text-3">(opcional)</span></label><input class="input" id="sb-emitido" name="emitidoEn" type="date" /></div>
      <div class="field"><label class="field__label" for="sb-vence">Vence el ${vigencia ? h`<span class="chip chip--sm" data-tone="warning"><span>Recomendado</span></span>` : h`<span class="text-3">(opcional)</span>`}</label><input class="input" id="sb-vence" name="venceEn" type="date" /></div>
    </div>
    <div class="subida__acciones">
      <button class="btn btn--ghost btn--sm" type="button" data-quitar>Cancelar</button>
      <button class="btn btn--primary" type="button" data-enviar>${icono('upload')}Subir archivo</button>
    </div>`;
}

function panelResultado(tono, icon, titulo, texto) {
  return h`<div class="subida__aviso" data-tone="${tono}" role="${tono === 'danger' ? 'alert' : 'status'}">${icono(icon)}<div><strong>${titulo}</strong>${texto ? h`<span>${texto}</span>` : ''}</div></div>`;
}

/** Interpreta el ResultadoSubida de DOC-01/02/03/15 como un aviso para la persona. */
export function resultadoDeSubida(r) {
  const estado = r?.documento?.estadoSeguridad;
  if (estado === 'CUARENTENA') {
    return {
      tono: 'warning',
      icon: 'shield',
      titulo: 'En cuarentena, pendiente de revisión del administrador',
      texto: 'El archivo quedó guardado pero no se puede descargar ni usar hasta que se revise.',
    };
  }
  const duplicado = r?.duplicadoDe
    ? 'Ya existía un archivo idéntico de este cliente; se conserva el historial de ambos.'
    : 'Se calculó su huella SHA-256 en el servidor.';
  return { tono: 'success', icon: 'check-circle', titulo: 'Archivo disponible', texto: duplicado };
}

function resultadoDeError(e) {
  if (e instanceof ApiError && e.codigo === 'ARCHIVO_RECHAZADO') {
    return panelResultado(
      'danger',
      'x-circle',
      'Archivo rechazado por seguridad',
      `${e.extra?.motivo ?? e.detail}. No se guardó el contenido.`,
    );
  }
  if (e instanceof ApiError && e.codigo === 'ARCHIVO_DEMASIADO_GRANDE') {
    const max = e.extra?.maxBytes ? ` (máximo ${formatearBytes(e.extra.maxBytes)})` : '';
    return panelResultado(
      'danger',
      'alert',
      'El archivo es demasiado grande',
      `Reduce su tamaño${max}.`,
    );
  }
  const texto = e instanceof ApiError ? e.detail : 'No se pudo subir el archivo.';
  const titulo = (e instanceof ApiError && TITULOS_PDF[e.codigo]) || 'No se pudo subir';
  return panelResultado('danger', 'alert', titulo, texto);
}

/** Motivos de rechazo del contenido de un PDF y del archivo repetido (el detalle lo da el servidor). */
const TITULOS_PDF = {
  PDF_VACIO: 'El PDF está en blanco',
  PDF_SIN_PAGINAS: 'El PDF no tiene páginas',
  PDF_DEMASIADAS_PAGINAS: 'Demasiadas páginas para este documento',
  PDF_PROTEGIDO: 'El PDF tiene contraseña',
  PDF_ILEGIBLE: 'El PDF está dañado',
  DOCUMENTO_DUPLICADO: 'Ese archivo ya se usó en otro requisito',
};

/**
 * @param {HTMLElement} zona elemento `[data-subida]`
 * @param {{ limites?: any, alSubir: (archivo: File, extra: { emitidoEn?: string, venceEn?: string }, alProgreso: (f: number) => void) => Promise<any>, alTerminar?: (resultado: any) => void }} o
 */
export function iniciarSubida(zona, { limites, alSubir, alTerminar }) {
  const ficha = zona.querySelector('[data-ficha]');
  const progreso = zona.querySelector('[data-progreso]');
  const resultado = zona.querySelector('[data-resultado]');
  const area = zona.querySelector('.filedrop');
  const estado = (e) => {
    zona.dataset.estado = e;
  };
  let archivo = null;

  const mostrarError = (fragmento) => montar(resultado, fragmento);
  const limpiar = () => {
    archivo = null;
    ficha.hidden = true;
    progreso.hidden = true;
    montar(ficha, h``);
    estado('reposo');
    zona.querySelectorAll('[data-archivo]').forEach((i) => {
      i.value = '';
    });
  };

  function elegir(f) {
    if (!f) return;
    montar(resultado, h``);
    const problema = problemaDeArchivo(f, limites);
    if (problema) {
      mostrarError(panelResultado('danger', 'alert', 'No se puede subir este archivo', problema));
      return;
    }
    archivo = f;
    montar(ficha, fichaDe(f, zona.dataset.vigencia === 'true'));
    ficha.hidden = false;
    estado('elegido');
    ficha.querySelector('[data-enviar]')?.focus({ preventScroll: true });
  }

  function pintarProgreso(fraccion) {
    const pct = Math.round(fraccion * 100);
    const analizando = fraccion >= 1;
    montar(
      progreso,
      h`<div class="subida__linea"><span>${analizando ? 'Analizando el contenido…' : `Subiendo ${archivo?.name ?? ''}`}</span><b>${analizando ? '' : `${pct} %`}</b></div>
      <div class="progress" role="progressbar" aria-valuemin="0" aria-valuemax="100" aria-valuenow="${pct}" aria-label="Progreso de la subida" data-analizando="${String(analizando)}"><i style="--v: ${fraccion.toFixed(3)}"></i></div>`,
    );
  }

  async function enviar() {
    if (!archivo || zona.dataset.estado === 'subiendo') return;
    const extra = {
      emitidoEn: ficha.querySelector('[name="emitidoEn"]')?.value || undefined,
      venceEn: ficha.querySelector('[name="venceEn"]')?.value || undefined,
    };
    estado('subiendo');
    ficha.hidden = true;
    progreso.hidden = false;
    montar(resultado, h``);
    pintarProgreso(0);
    try {
      const r = await alSubir(archivo, extra, pintarProgreso);
      const res = resultadoDeSubida(r);
      estado('listo');
      progreso.hidden = true;
      mostrarError(panelResultado(res.tono, res.icon, res.titulo, res.texto));
      setTimeout(() => alTerminar?.(r), res.tono === 'warning' ? 2600 : 900);
    } catch (e) {
      if (e instanceof DOMException && e.name === 'AbortError') return;
      progreso.hidden = true;
      limpiar();
      mostrarError(resultadoDeError(e));
    }
  }

  zona.addEventListener('change', (e) => {
    const t = e.target;
    if (t instanceof HTMLInputElement && t.type === 'file') elegir(t.files?.[0]);
  });
  zona.addEventListener('click', (e) => {
    const t = e.target instanceof Element ? e.target : null;
    if (t?.closest('[data-quitar]')) {
      limpiar();
      montar(resultado, h``);
    }
    if (t?.closest('[data-enviar]')) enviar();
  });

  // arrastrar y soltar (el contador evita el parpadeo al pasar por los hijos)
  let dentro = 0;
  area.addEventListener('dragenter', (e) => {
    e.preventDefault();
    dentro += 1;
    area.dataset.over = 'true';
  });
  area.addEventListener('dragover', (e) => e.preventDefault());
  area.addEventListener('dragleave', () => {
    dentro = Math.max(0, dentro - 1);
    if (dentro === 0) delete area.dataset.over;
  });
  area.addEventListener('drop', (e) => {
    e.preventDefault();
    dentro = 0;
    delete area.dataset.over;
    elegir(e.dataTransfer?.files?.[0]);
  });
}
