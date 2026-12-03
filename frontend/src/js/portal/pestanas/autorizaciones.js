// Pestaña Autorizaciones de la ficha del cliente (POD-08..11): finalidad, base aplicable y aviso de privacidad vigente.
import { abrirDialogo } from '../../components/dialogos.js';
import { manejarError } from '../../components/errores.js';
import { chipEstadoSeguro } from '../../components/estados.js';
import { toast } from '../../components/toast.js';
import { ApiError, apiGet, apiPost } from '../../core/api.js';
import { formatearFecha, formatearFechaHora } from '../../core/format.js';
import { h } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { avisoVigente } from '../datos.js';
import { hoyPanama, sumarDias } from '../dominio.js';
import { vacioIlustrado } from '../ui.js';

export const ENTIDADES = Object.freeze({
  TE: 'Tribunal Electoral',
  CSS: 'Caja de Seguro Social',
  RP: 'Registro Público',
});

const BASES = [
  'Consentimiento informado del titular',
  'Ejecución del encargo profesional',
  'Cumplimiento de una obligación legal',
];

const REQ = h`<span class="text-3">(obligatorio)</span>`;

function tarjeta(a, puedeRevocar, i) {
  return h`<article class="panel autoriz" data-autoriz="${a.id}" data-estado-aut="${a.estado}" data-reveal="soft" style="--i: ${Math.min(i, 6)}">
    <header class="poder__cab">
      <span class="orb">${icono('shield', 'i--sm')}</span>
      <div class="poder__titulo"><h3>${a.finalidad}</h3><small>Base: ${a.baseAplicable}</small></div>
      <span class="poder__estado">${chipEstadoSeguro(a.estado)}</span>
    </header>
    <ul class="chips" aria-label="Entidades autorizadas">${a.entidades.map((e) => h`<li class="chip" data-tone="info" title="${ENTIDADES[e] ?? e}">${icono('building', 'i--sm')}<span>${e}</span></li>`)}</ul>
    <dl class="datos datos--compacto">
      <div class="dato"><dt>Aviso aceptado</dt><dd>Versión ${a.avisoVersion} <span class="mono text-3" title="SHA-256 ${a.avisoHash}">${a.avisoHash.slice(0, 10)}…</span></dd></div>
      <div class="dato"><dt>Vigente hasta</dt><dd>${a.vigenteHasta ? formatearFecha(a.vigenteHasta) : 'Sin fecha'}</dd></div>
      <div class="dato"><dt>Registrada por</dt><dd>${a.registradaPorNombre}<small class="text-3"> · ${formatearFechaHora(a.registradaEn)}${a.ipRegistro ? ` · IP ${a.ipRegistro}` : ''}</small></dd></div>
      ${a.motivoRevocacion ? h`<div class="dato"><dt>Motivo de revocación</dt><dd>${a.motivoRevocacion}</dd></div>` : ''}
    </dl>
    ${puedeRevocar && a.estado === 'VIGENTE' ? h`<div class="poder__acciones"><button class="btn btn--ghost btn--sm" type="button" data-revocar-aut="${a.id}">${icono('x-circle', 'i--sm')}Revocar</button></div>` : ''}
  </article>`;
}

function cuerpoRegistro(aviso, hoy) {
  return h`<div class="field"><label class="field__label" for="au-fin">Finalidad ${REQ}</label><textarea class="textarea" id="au-fin" name="finalidad" rows="2" maxlength="300" data-validate="requerido" placeholder="Para qué se consultará, por ejemplo: verificar identidad y vínculo del solicitante"></textarea></div>
    <div class="field"><label class="field__label" for="au-base">Base aplicable ${REQ}</label><input class="input" id="au-base" name="baseAplicable" type="text" list="au-bases" maxlength="200" value="${BASES[0]}" data-validate="requerido" /><datalist id="au-bases">${BASES.map((b) => h`<option value="${b}"></option>`)}</datalist></div>
    <fieldset class="field facultades"><legend class="field__label">Entidades a consultar ${REQ}</legend>
      ${Object.entries(ENTIDADES).map(([c, t]) => h`<label class="check"><input type="checkbox" name="entidades" value="${c}" /><span>${t} <span class="text-3">(${c})</span></span></label>`)}
      <p class="field__hint">Las consultas se limitan a respuestas de sí/no con datos mínimos.</p>
    </fieldset>
    <div class="field"><label class="field__label" for="au-hasta">Vigente hasta</label><input class="input" id="au-hasta" name="vigenteHasta" type="date" min="${hoy}" value="${sumarDias(hoy, 365)}" /></div>
    <section class="aviso" aria-labelledby="au-aviso-t">
      <div class="aviso__cab"><strong id="au-aviso-t">Aviso de privacidad vigente</strong><span class="chip chip--sm" data-tone="violet"><span>Versión ${aviso.version}</span></span></div>
      <div class="aviso__texto" tabindex="0" role="region" aria-label="Texto del aviso de privacidad">${aviso.texto}</div>
      <p class="field__hint">Vigente desde ${formatearFecha(aviso.vigenteDesde)} · huella <span class="mono">${aviso.hashSha256.slice(0, 12)}…</span>. La versión queda fijada aunque se publique otra.</p>
    </section>
    <label class="check"><input type="checkbox" name="confirmaAviso" data-validate="requerido-check" /><span>Confirmo que el cliente conoció el aviso de privacidad ${aviso.version} y autoriza estas consultas.</span></label>`;
}

function cargaDe(form, aviso) {
  const entidades = [...form.querySelectorAll('input[name="entidades"]:checked')].map(
    (i) => i.value,
  );
  if (entidades.length === 0) {
    throw new ApiError({
      status: 422,
      codigo: 'VALIDACION',
      detail: 'Elige al menos una entidad.',
    });
  }
  if (!form.elements.namedItem('confirmaAviso').checked) {
    throw new ApiError({
      status: 422,
      codigo: 'CONFIRMACION_REQUERIDA',
      detail: 'Confirma que el cliente conoció el aviso de privacidad.',
    });
  }
  const v = (n) => form.elements.namedItem(n).value.trim();
  return {
    finalidad: v('finalidad'),
    baseAplicable: v('baseAplicable'),
    avisoVersion: aviso.version,
    confirmaAviso: true,
    entidades,
    vigenteHasta: v('vigenteHasta') || undefined,
  };
}

export async function registrar(k) {
  const aviso = await avisoVigente();
  const ok = await abrirDialogo({
    titulo: 'Registrar autorización de consulta',
    descripcion: `Cliente: ${k.c.nombreCompleto}. Sin esta autorización no se puede consultar a las entidades.`,
    cuerpo: cuerpoRegistro(aviso, hoyPanama()),
    confirmar: 'Registrar autorización',
    ancho: '38rem',
    alEnviar: (form) =>
      apiPost(`/clientes/${k.c.clienteId}/autorizaciones-consulta`, cargaDe(form, aviso)),
  });
  if (ok)
    toast({
      titulo: 'Autorización registrada',
      texto: `Aviso ${ok.avisoVersion}`,
      tono: 'success',
    });
  return ok;
}

async function revocar(k, a) {
  const ok = await abrirDialogo({
    titulo: 'Revocar autorización',
    descripcion: `Se dejarán de poder consultar ${a.entidades.join(', ')} para «${a.finalidad}».`,
    cuerpo: h`<div class="field"><label class="field__label" for="au-rv">Motivo ${REQ}</label><textarea class="textarea" id="au-rv" name="motivo" rows="3" maxlength="500" data-validate="requerido"></textarea></div>`,
    confirmar: 'Revocar',
    tono: 'danger',
    alEnviar: (form) =>
      apiPost(`/autorizaciones-consulta/${a.id}/revocar`, {
        motivo: form.elements.namedItem('motivo').value.trim(),
      }),
  });
  if (ok) toast({ titulo: 'Autorización revocada', tono: 'success' });
  return ok;
}

/** @param {any} k controlador de la ficha del cliente */
export async function cargar(k) {
  const lista = await apiGet(`/clientes/${k.c.clienteId}/autorizaciones-consulta`);
  const puedeRegistrar =
    k.c.estado === 'ACTIVO' && k.c.fichaCompleta && ['TITULAR', 'DELEGADO'].includes(k.c.nivel);
  const puedeRevocar = k.c.nivel === 'TITULAR';
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    <h2 class="sr-only">Autorizaciones de consulta</h2>
    <div class="barra-pestana">
      <p class="text-2">Cada consulta a entidades exige una autorización con finalidad, base y el aviso de privacidad aceptado.</p>
      ${puedeRegistrar ? h`<button class="btn btn--primary btn--sm" type="button" data-registrar-aut>${icono('plus', 'i--sm')}Registrar autorización</button>` : ''}
    </div>
    ${
      lista.length
        ? h`<div class="poderes">${lista.map((a, i) => tarjeta(a, puedeRevocar, i))}</div>`
        : vacioIlustrado({
            icono: 'shield',
            titulo: 'Sin autorizaciones de consulta',
            texto:
              'Sin una autorización vigente, el portal no consulta al TE, CSS ni RP para este cliente.',
          })
    }
  </div>`;
  return {
    frag,
    alMontar(panel) {
      panel.addEventListener('click', async (ev) => {
        const t = ev.target instanceof Element ? ev.target : null;
        try {
          if (t?.closest('[data-registrar-aut]') && (await registrar(k)))
            k.pestana('autorizaciones', true);
          const rev = t?.closest('[data-revocar-aut]');
          const a = rev && lista.find((x) => x.id === rev.dataset.revocarAut);
          if (a && (await revocar(k, a))) k.pestana('autorizaciones', true);
        } catch (e) {
          manejarError(e);
        }
      });
    },
  };
}
