// Pestañas de poder: «Poder» del expediente (con el panel ¿Puede actuar?) y «Poderes» de la ficha del cliente.
import { manejarError } from '../../components/errores.js';
import { apiGet } from '../../core/api.js';
import { h, montar } from '../../core/html.js';
import { icono } from '../../core/iconos.js';
import { hoyPanama } from '../dominio.js';
import { vacioIlustrado } from '../ui.js';
import {
  FACULTADES,
  enlazarPoderes,
  listaPoderes,
  poderesDeCliente,
  puedeRegistrarPoder,
  registrarPoder,
} from './poderes.js';

const AYUDAS = {
  SIN_PODER:
    'Registra un poder de representación para el abogado responsable desde la ficha del cliente.',
  PODER_EN_REVISION:
    'Espera la decisión del revisor independiente; mientras tanto puedes seguir preparando el borrador.',
  PODER_VENCIDO: 'Registra un poder nuevo con vigencia actual.',
  PODER_NO_INICIADO: 'El poder aún no entra en vigor: revisa su fecha de inicio.',
  PODER_REVOCADO: 'Registra un poder nuevo desde la ficha del cliente.',
  PODER_RECHAZADO: 'El revisor rechazó el poder. Registra uno corregido.',
  FACULTAD_NO_CUBIERTA: 'El poder vigente no incluye esta facultad.',
  RESPONSABLE_NO_HABILITADO:
    'Quien actúa debe ser el abogado habilitado; revisa la asignación del responsable.',
  IDONEIDAD_NO_VIGENTE:
    'La idoneidad del abogado no está vigente: avisa al administrador del bufete.',
};

/* ------------------------------ ¿Puede actuar? ------------------------------ */

/** Veredicto explicado: sí/no y, si no, cada motivo con lo que hay que hacer. */
export function veredicto(r, facultad) {
  const alcance = facultad ? `«${FACULTADES[facultad] ?? facultad}»` : 'cualquier facultad';
  if (r.puede) {
    return h`<div class="veredicto" data-puede="true" role="status">
      <span class="veredicto__sello">${icono('check-circle', 'i--xl')}</span>
      <div><strong>Puede actuar</strong><p>Hay un poder aprobado y vigente el ${r.fecha} para ${alcance}. Registrar la actuación sigue siendo manual: el portal no envía nada al SNM.</p></div>
    </div>`;
  }
  return h`<div class="veredicto" data-puede="false" role="status">
    <span class="veredicto__sello">${icono('x-circle', 'i--xl')}</span>
    <div><strong>No puede actuar todavía</strong>
      <p>Preparar el borrador sí es posible; actuar ante el SNM exige poder aprobado y vigente.</p>
      <ul class="motivos">${r.motivos.map((m) => h`<li data-codigo="${m.codigo}">${icono('alert', 'i--sm')}<span><b>${m.mensaje}</b>${AYUDAS[m.codigo] ? h`<small>${AYUDAS[m.codigo]}</small>` : ''}</span></li>`)}</ul>
    </div>
  </div>`;
}

function panelActuar() {
  return h`<section class="panel actuar" aria-labelledby="h-actuar" data-actuar>
    <div class="panel__head"><h2 id="h-actuar">¿Puede actuar?</h2>
      <span class="actuar__ctl">
        <label class="sr-only" for="ac-facultad">Facultad</label>
        <select class="select select--chico" id="ac-facultad" name="facultad"><option value="">Cualquier facultad</option>${Object.entries(FACULTADES).map(([c, t]) => h`<option value="${c}">${t}</option>`)}</select>
        <label class="sr-only" for="ac-fecha">Fecha</label>
        <input class="input input--chico" id="ac-fecha" name="fecha" type="date" value="${hoyPanama()}" />
      </span>
    </div>
    <div data-veredicto aria-live="polite">${h`<span class="skel skel--block"></span>`}</div>
    <p class="note">${icono('info', 'i--sm')}<span>Asignar un responsable o delegar a un asistente no otorga poder. El veredicto lo calcula el servidor con la misma regla que bloqueará las actuaciones.</span></p>
  </section>`;
}

async function consultarVeredicto(k, panel) {
  const zona = panel.querySelector('[data-veredicto]');
  const facultad = panel.querySelector('[name="facultad"]').value;
  const fecha = panel.querySelector('[name="fecha"]').value;
  const r = await apiGet(`/expedientes/${k.x.id}/puede-actuar`, {
    params: { facultad: facultad || undefined, fecha: fecha || undefined },
  });
  montar(zona, veredicto(r, facultad));
}

/* ------------------------------ lista de poderes ------------------------------ */

function barraPoderes(cliente, registrable) {
  return h`<div class="barra-pestana">
    <p class="text-2">Poderes de ${cliente.nombre}. Nacen «en revisión»; solo un revisor independiente los aprueba.</p>
    ${registrable ? h`<button class="btn btn--primary btn--sm" type="button" data-registrar-poder>${icono('plus', 'i--sm')}Registrar poder</button>` : ''}
  </div>`;
}

function cuerpoPoderes(lista) {
  if (lista.length > 0) return listaPoderes(lista);
  return vacioIlustrado({
    icono: 'scale',
    titulo: 'Sin poderes registrados',
    texto:
      'Registra el poder para que el abogado pueda actuar ante el SNM. Preparar borradores no lo necesita.',
  });
}

function enlazarLista(panel, estado, recargar, cliente) {
  enlazarPoderes(panel, { poderes: () => estado.lista, alCambiar: recargar });
  panel.addEventListener('click', async (ev) => {
    if (!(ev.target instanceof Element) || !ev.target.closest('[data-registrar-poder]')) return;
    try {
      if (await registrarPoder(cliente)) recargar();
    } catch (e) {
      manejarError(e);
    }
  });
}

/** Pestaña «Poder» del expediente: veredicto + poderes del cliente. */
export async function cargarExpediente(k) {
  const cliente = { clienteId: k.x.clienteId, nombre: k.x.clienteNombre };
  const [lista] = await Promise.allSettled([poderesDeCliente(cliente.clienteId)]);
  const estado = { lista: lista.status === 'fulfilled' ? lista.value : [] };
  const frag = h`<div class="stack" style="--stack: 1.1rem">
    ${panelActuar()}
    ${lista.status === 'fulfilled' ? h`${barraPoderes(cliente, puedeRegistrarPoder())}<div data-lista>${cuerpoPoderes(estado.lista)}</div>` : h`<p class="note">${icono('lock', 'i--sm')}<span>Tu relación con este caso no incluye ver los poderes del cliente.</span></p>`}
  </div>`;
  return {
    frag,
    alMontar(panel) {
      const recargar = () => k.pestana('poder', true);
      consultarVeredicto(k, panel).catch((e) => manejarError(e));
      panel
        .querySelector('.actuar__ctl')
        .addEventListener('change', () =>
          consultarVeredicto(k, panel).catch((e) => manejarError(e)),
        );
      enlazarLista(panel, estado, recargar, cliente);
    },
  };
}

/** Pestaña «Poderes» de la ficha del cliente. */
export async function cargarCliente(k) {
  const cliente = { clienteId: k.c.clienteId, nombre: k.c.nombreCompleto };
  const lista = await poderesDeCliente(cliente.clienteId);
  const estado = { lista };
  const registrable = puedeRegistrarPoder() && k.c.estado === 'ACTIVO';
  return {
    frag: h`<div class="stack" style="--stack: 1.1rem"><h2 class="sr-only">Poderes de representación</h2>${barraPoderes(cliente, registrable)}<div data-lista>${cuerpoPoderes(lista)}</div></div>`,
    alMontar(panel) {
      enlazarLista(panel, estado, () => k.pestana('poderes', true), cliente);
    },
  };
}
