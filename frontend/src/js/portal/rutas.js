/**
 * Mapa de pantallas del portal autenticado (PLANIFICACION 7.10.3, P01-P24).
 * Las fases siguientes reemplazan cada vista placeholder por la real conectada a la API.
 */

export const GRUPOS = Object.freeze({
  trabajo: 'Trabajo',
  admin: 'Administración',
  cuenta: 'Cuenta y sistema',
});

/**
 * @typedef {object} Ruta
 * @property {string} id Pantalla del plan (P01...)
 * @property {string} patron Ruta con parametros :nombre; `*` al final = cualquier subruta
 * @property {string} titulo
 * @property {string} icono id del sprite
 * @property {'trabajo'|'admin'|'cuenta'|null} grupo grupo de menu (null = no aparece)
 * @property {string} rol quien la usa
 * @property {string} hu historias de usuario relacionadas
 * @property {string} fase fase que la conecta a datos reales
 * @property {string} desc
 * @property {{ titulo: string, texto: string, cta?: string }} vacio
 * @property {Array<{ id: string, titulo: string, pantalla?: string }>} [tabs]
 * @property {Array<{ texto: string, icono: string }>} [acciones]
 * @property {string} [vista] modulo de vista propia en ./views/
 */

/** @type {Ruta[]} */
export const RUTAS = [
  {
    id: 'P01',
    patron: '/app',
    titulo: 'Inicio',
    icono: 'home',
    grupo: 'trabajo',
    rol: 'Todos los roles',
    hu: 'HU-043 · 129 · 130',
    fase: 'Fases 4 y 9',
    desc: 'Selección de trámite y tablero de la cartera.',
    vacio: {
      titulo: 'Aún no hay actividad',
      texto: 'Cuando haya clientes y expedientes, aquí verás tu tablero.',
    },
    vista: 'inicio',
  },
  {
    id: 'P02',
    patron: '/app/clientes',
    titulo: 'Clientes',
    icono: 'users',
    grupo: 'trabajo',
    rol: 'Abogado · Asistente · Revisor',
    hu: 'HU-004 a 006 · 017 · 032',
    fase: 'Fase 3',
    desc: 'Cartera paginada con búsqueda por nombre, apellido o RUEX, filtros y alta de clientes.',
    vacio: {
      titulo: 'Tu cartera está vacía',
      texto:
        'Crea tu primer cliente para empezar a preparar expedientes. El cliente no necesita cuenta.',
      cta: 'Nuevo cliente',
    },
    vista: 'clientes',
  },
  {
    id: 'P03',
    patron: '/app/clientes/nuevo',
    titulo: 'Nuevo cliente',
    icono: 'id-card',
    grupo: null,
    rol: 'Abogado',
    hu: 'HU-001 a 003 · 008 · 134',
    fase: 'Fase 3',
    desc: 'Alta de cliente con aviso de duplicado en vivo y abogado titular preseleccionado.',
    vacio: {
      titulo: 'Formulario de cliente',
      texto: 'El formulario se conecta a la API en la Fase 3.',
    },
    padre: '/app/clientes',
    vista: 'clienteForm',
  },
  {
    id: 'P03',
    patron: '/app/clientes/:id/editar',
    titulo: 'Editar cliente',
    icono: 'pen',
    grupo: null,
    rol: 'Abogado',
    hu: 'HU-002 · 003 · 134',
    fase: 'Fase 3',
    desc: 'Edición de la ficha del cliente con control de versiones y aviso de cambios sin guardar.',
    vacio: {
      titulo: 'Edición de cliente',
      texto: 'El formulario se conecta a la API en la Fase 3.',
    },
    padre: '/app/clientes',
    vista: 'clienteForm',
  },
  {
    id: 'P04',
    patron: '/app/clientes/:id',
    titulo: 'Ficha del cliente',
    icono: 'user',
    grupo: null,
    rol: 'Según relación con el cliente',
    hu: 'HU-007 · 009 · 012 a 016 · 033 a 042',
    fase: 'Fases 3 y 5',
    desc: 'Datos, expedientes, documentos, poderes, autorizaciones, titularidad y delegaciones del cliente.',
    vacio: { titulo: 'Cliente no cargado', texto: 'La ficha se conecta a la API en la Fase 3.' },
    padre: '/app/clientes',
    tabs: [
      { id: 'datos', titulo: 'Datos' },
      { id: 'expedientes', titulo: 'Expedientes' },
      { id: 'documentos', titulo: 'Documentos' },
      { id: 'poderes', titulo: 'Poderes' },
      { id: 'autorizaciones', titulo: 'Autorizaciones' },
      { id: 'titularidad', titulo: 'Titularidad' },
      { id: 'delegaciones', titulo: 'Delegaciones' },
    ],
    vista: 'clienteFicha',
  },
  {
    id: 'P05',
    patron: '/app/expedientes',
    titulo: 'Expedientes',
    icono: 'folder',
    grupo: 'trabajo',
    rol: 'Según relación con el caso',
    hu: 'HU-022 a 025 · 027 · 028 · 031 · 032 · 131',
    fase: 'Fase 4',
    desc: 'Lista con filtros combinables por fase, seguimiento SNM, vencimiento, cliente y «solo míos».',
    vacio: {
      titulo: 'Todavía no hay expedientes',
      texto:
        'Los expedientes se abren desde la ficha de un cliente, después de elegir la modalidad.',
      cta: 'Ir a clientes',
    },
    vista: 'expedientes',
  },
  {
    id: 'P06',
    patron: '/app/expedientes/nuevo',
    titulo: 'Nuevo expediente',
    icono: 'plus',
    grupo: null,
    rol: 'Abogado titular',
    hu: 'HU-019 · 020',
    fase: 'Fase 4',
    desc: 'Elige la modalidad del catálogo y el cliente. El expediente nace como borrador.',
    vacio: { titulo: 'Nuevo expediente', texto: 'Elige modalidad y cliente.' },
    padre: '/app/expedientes',
    vista: 'expedienteNuevo',
  },
  {
    id: 'P07',
    patron: '/app/expedientes/:id/formulario',
    titulo: 'Formulario del expediente',
    icono: 'file-check',
    grupo: null,
    rol: 'Preparador',
    hu: 'HU-044 a 056 · 134',
    fase: 'Fase 5',
    desc: 'Asistente por pasos con campos condicionales, guardado de borrador y fuente oficial del catálogo.',
    vacio: {
      titulo: 'Asistente de formulario',
      texto: 'El asistente se conecta al catálogo en la Fase 5.',
    },
    padre: '/app/expedientes',
    vista: 'expedienteDetalle',
    tabInicial: 'formulario',
  },
  {
    id: 'P06',
    patron: '/app/expedientes/:id',
    titulo: 'Expediente',
    icono: 'folder',
    grupo: null,
    rol: 'Según relación con el caso',
    hu: 'HU-009 · 019 a 021 · 026 · 055 · 092 · 098',
    fase: 'Fases 4 a 8',
    desc: 'Fase y seguimiento por separado, responsable, revisor, vencimiento y las pestañas del caso.',
    vacio: {
      titulo: 'Expediente no cargado',
      texto: 'El expediente se conecta a la API en la Fase 4.',
    },
    padre: '/app/expedientes',
    vista: 'expedienteDetalle',
    tabs: [
      { id: 'resumen', titulo: 'Resumen' },
      { id: 'formulario', titulo: 'Formulario', pantalla: 'P07' },
      { id: 'documentos', titulo: 'Documentos', pantalla: 'P08' },
      { id: 'poder', titulo: 'Poder', pantalla: 'P14' },
      { id: 'comprobaciones', titulo: 'Comprobaciones', pantalla: 'P09' },
      { id: 'revision', titulo: 'Revisión', pantalla: 'P10' },
      { id: 'seguimiento', titulo: 'Seguimiento SNM', pantalla: 'P11' },
      { id: 'historial', titulo: 'Historial' },
    ],
  },
  {
    id: 'P08',
    patron: '/app/documentos',
    titulo: 'Documentos',
    icono: 'doc',
    grupo: 'trabajo',
    rol: 'Según relación con el caso',
    hu: 'HU-058 a 071 · 129',
    fase: 'Fase 6',
    desc: 'Historial de archivos autorizados, con estado, versiones y cuarentena visible para el administrador.',
    vacio: {
      titulo: 'Sin documentos todavía',
      texto:
        'Los archivos que adjuntes a un expediente aparecerán aquí, con su huella y su estado.',
    },
    vista: 'documentos',
  },
  {
    id: 'P12',
    patron: '/app/agenda',
    titulo: 'Agenda',
    icono: 'calendar',
    grupo: 'trabajo',
    rol: 'Según relación con el caso',
    hu: 'HU-026 a 030',
    fase: 'Fase 4',
    desc: 'Citas futuras y vencimientos, con filtro por fecha y alertas de plazo cercano.',
    vacio: {
      titulo: 'Nada en la agenda',
      texto: 'Las citas registradas y los vencimientos de tus casos se muestran aquí.',
    },
    vista: 'agenda',
  },
  {
    id: 'P13',
    patron: '/app/notificaciones',
    titulo: 'Notificaciones',
    icono: 'bell',
    grupo: 'trabajo',
    rol: 'Todos los roles',
    hu: 'HU-030',
    fase: 'Fase 4',
    desc: 'Avisos del portal sin duplicados, con marca de leído y contador en la campana.',
    vacio: {
      titulo: 'Estás al día',
      texto: 'No tienes notificaciones nuevas. Los avisos de plazos y revisiones llegarán aquí.',
    },
    vista: 'notificaciones',
  },
  {
    id: 'P25',
    patron: '/app/catalogo',
    titulo: 'Catálogo de trámites',
    icono: 'layers',
    grupo: 'trabajo',
    rol: 'Todos los roles',
    hu: 'HU-043 · 055 · 057',
    fase: 'Fase 4',
    desc: 'Modalidades, requisitos con su fuente y fecha de revisión. Configuración del proveedor, no interpretación legal.',
    vacio: { titulo: 'Sin modalidades', texto: 'El proveedor aún no publicó el catálogo.' },
    vista: 'catalogo',
  },
  {
    id: 'P10',
    patron: '/app/revision',
    titulo: 'Revisión',
    icono: 'inbox',
    grupo: 'trabajo',
    rol: 'Revisor',
    hu: 'HU-036 · 037 · 093 a 099',
    fase: 'Fase 8',
    desc: 'Bandeja de casos asignados y poderes por revisar, con preflight de aprobación.',
    vacio: {
      titulo: 'Bandeja de revisión vacía',
      texto: 'Cuando un abogado remita un caso a revisión y te lo asigne, lo verás aquí.',
    },
    vista: 'revision',
  },
  {
    id: 'P15',
    patron: '/app/reportes',
    vista: 'reportes',
    titulo: 'Reportes',
    icono: 'bar-chart',
    grupo: 'admin',
    rol: 'Administrador · Auditor',
    hu: 'HU-137 a 143',
    fase: 'Fase 9',
    desc: 'Línea base, preparación, subsanaciones y disponibilidad de entidades, con datos reales.',
    vacio: {
      titulo: 'Sin datos suficientes',
      texto:
        'Los reportes se calculan con los casos reales del bufete. Si no hay muestra suficiente, el portal lo dice.',
    },
  },
  {
    id: 'P16',
    patron: '/app/equipo',
    vista: 'equipo',
    titulo: 'Equipo',
    icono: 'users',
    grupo: 'admin',
    rol: 'Administrador',
    hu: 'HU-113 · 157 a 160',
    fase: 'Fase 2',
    desc: 'Miembros, roles, idoneidad, invitaciones y matriz de permisos.',
    vacio: {
      titulo: 'Aún no hay otros miembros',
      texto:
        'Invita a tu equipo y asigna roles. La matriz de permisos explica qué puede hacer cada uno.',
      cta: 'Invitar miembro',
    },
    acciones: [{ texto: 'Invitar miembro', icono: 'mail' }],
  },
  {
    id: 'P17',
    patron: '/app/bufete',
    vista: 'bufete',
    titulo: 'Perfil del bufete',
    icono: 'building',
    grupo: 'admin',
    rol: 'Administrador',
    hu: 'HU-030 · 125 · 157',
    fase: 'Fase 2',
    desc: 'Razón social, contacto, umbral de alertas y política de retención.',
    vacio: {
      titulo: 'Perfil por completar',
      texto: 'Aquí configurarás los datos del bufete y el umbral de alertas de plazo.',
    },
  },
  {
    id: 'P18',
    patron: '/app/licencia',
    titulo: 'Licencia y pagos',
    icono: 'card',
    grupo: 'admin',
    rol: 'Administrador',
    hu: 'HU-161 a 164',
    fase: 'Fase 9',
    desc: 'Vigencia, condiciones, política de licencia vencida y pagos simulados.',
    vacio: {
      titulo: 'Sin movimientos de licencia',
      texto:
        'La vigencia y los pagos aparecerán aquí. Los pagos del entorno de demostración son simulados.',
    },
  },
  {
    id: 'P20',
    patron: '/app/auditoria',
    vista: 'auditoria',
    titulo: 'Auditoría',
    icono: 'history',
    grupo: 'admin',
    rol: 'Administrador · Auditor',
    hu: 'HU-084 · 099 · 118',
    fase: 'Fase 2',
    desc: 'Eventos filtrables y verificación de la cadena de hash.',
    vacio: {
      titulo: 'Sin eventos registrados',
      texto:
        'Cada acción relevante queda encadenada por hash. Aquí podrás verificar que nada se alteró.',
    },
    acciones: [{ texto: 'Verificar cadena', icono: 'link' }],
  },
  {
    id: 'P21',
    patron: '/app/privacidad',
    vista: 'privacidad',
    titulo: 'Privacidad y seguridad',
    icono: 'shield',
    grupo: 'admin',
    rol: 'Administrador · Auditor (consulta)',
    hu: 'HU-125 · 126 · 128',
    fase: 'Fase 9',
    desc: 'Retención, solicitudes de derechos con plazos e incidentes.',
    vacio: {
      titulo: 'Sin solicitudes ni incidentes',
      texto: 'Las solicitudes de derechos y los incidentes se gestionan aquí, con sus plazos.',
    },
  },
  {
    id: 'P22',
    patron: '/app/soporte',
    titulo: 'Soporte del proveedor',
    icono: 'key',
    grupo: 'admin',
    rol: 'Administrador',
    hu: 'HU-167',
    fase: 'Fase 9',
    desc: 'Otorgar y revocar acceso excepcional con motivo, expediente y caducidad.',
    vacio: {
      titulo: 'Sin accesos excepcionales',
      texto:
        'El proveedor solo puede entrar a un caso si tú lo autorizas, por tiempo limitado y con auditoría.',
    },
  },
  {
    id: 'P19',
    patron: '/app/cuenta',
    titulo: 'Seguridad de la cuenta',
    icono: 'lock',
    grupo: 'cuenta',
    rol: 'Todos los roles',
    hu: 'HU-119 a 121 · 165 · 166',
    fase: 'Fases 2 y 9',
    desc: 'Clave, verificación en dos pasos, sesiones activas, tema y movimiento.',
    vacio: { titulo: 'Cuenta', texto: 'Ajustes de la cuenta.' },
    vista: 'cuenta',
  },
  {
    id: 'P23',
    patron: '/app/alcance',
    titulo: 'Alcance y estado',
    icono: 'layers',
    grupo: 'cuenta',
    rol: 'Todos los roles',
    hu: 'HU-153 · 155 · 156',
    fase: 'Fase 10',
    desc: 'Qué está implementado, simulado, pendiente de integración o planificado.',
    vacio: { titulo: 'Alcance', texto: 'Estado del alcance.' },
    vista: 'alcance',
  },
  {
    id: 'P24',
    patron: '/app/proveedor/*',
    titulo: 'Consola del proveedor',
    icono: 'sliders',
    grupo: 'cuenta',
    rol: 'Proveedor',
    hu: 'HU-057 · 090 · 162 · 164 · 167 a 169 · 172 a 174',
    fase: 'Fases 4 a 10',
    desc: 'Catálogo con fuente y aprobador, integraciones, bufetes y licencias, y accesos de soporte.',
    vacio: {
      titulo: 'Consola del proveedor',
      texto: 'Solo visible para el proveedor. Se conecta por etapas entre las fases 4 y 10.',
    },
    vista: 'proveedor',
  },
];

/** Entradas de la barra inferior (movil/tableta): 5 items, el ultimo abre «Mas». */
export const BARRA_INFERIOR = ['/app', '/app/clientes', '/app/expedientes', '/app/agenda'];

/**
 * @param {string} patron
 * @returns {RegExp}
 */
function aRegExp(patron) {
  const base = patron
    .replace(/[.+?^${}()|[\]\\]/g, '\\$&')
    .replace(/\/\*$/, '(?:/.*)?')
    .replace(/:[a-z]+/gi, '([^/]+)');
  return new RegExp(`^${base}/?$`);
}

const COMPILADAS = RUTAS.map((r) => ({ ruta: r, re: aRegExp(r.patron) }));

/** Quita las barras finales con un bucle lineal (sin expresion regular, sin retroceso). */
function quitarBarrasFinales(camino) {
  let fin = camino.length;
  while (fin > 1 && camino.charCodeAt(fin - 1) === 47) fin -= 1;
  return camino.slice(0, fin);
}

/**
 * Resuelve una ruta del portal. Las rutas estaticas ganan a las dinamicas (nuevo antes que :id).
 * @param {string} camino
 * @returns {{ ruta: Ruta, parametros: string[] } | null}
 */
export function resolverRuta(camino) {
  const limpio = quitarBarrasFinales(camino);
  const estaticas = COMPILADAS.filter(
    (c) => !c.ruta.patron.includes(':') && !c.ruta.patron.includes('*'),
  );
  for (const c of [...estaticas, ...COMPILADAS.filter((c) => !estaticas.includes(c))]) {
    const m = limpio.match(c.re);
    if (m) return { ruta: c.ruta, parametros: m.slice(1) };
  }
  return null;
}

/** Ruta de menu activa para una ruta (las subrutas resaltan a su padre). */
export function rutaDeMenu(ruta, camino) {
  if (ruta.grupo) return ruta.patron.endsWith('/*') ? ruta.patron.replace('/*', '') : ruta.patron;
  if (ruta.padre) return ruta.padre;
  return camino;
}
