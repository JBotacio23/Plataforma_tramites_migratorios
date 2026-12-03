import { h } from '../../core/html.js';
import { icono } from '../../core/iconos.js';

const GRUPOS = [
  {
    titulo: 'Implementado',
    tono: 'success',
    icono: 'check-circle',
    abierto: true,
    items: [
      'Ingreso con segundo factor obligatorio: activación, códigos de recuperación, cambio de teléfono y restablecimiento auditado',
      'Cada bufete aislado, con equipo, roles, invitaciones, idoneidad y matriz de permisos',
      'Cartera de clientes, delegaciones y expedientes con responsable, revisor y plazos',
      'Formularios del catálogo y documentos con control del archivo: un PDF en blanco o dañado se rechaza y cada requisito admite un solo archivo activo',
      'Poderes y autorizaciones de consulta con su vigencia',
      'Revisión por una persona distinta, subsanación y registro manual del seguimiento ante el SNM',
      'Agenda, avisos dentro del portal y reportes calculados con los datos registrados, exportables en CSV o JSON',
      'Privacidad: retención, solicitudes de derechos e incidentes',
      'Auditoría encadenada que permite verificar que no se alteró',
      'Uso desde teléfono y tableta',
      'Publicado con HTTPS, con pruebas automáticas antes de publicar, respaldo con restauración ensayada y contrato de la API',
    ],
  },
  {
    titulo: 'Simulado',
    tono: 'info',
    icono: 'stamp',
    items: [
      'Comprobaciones con TE, CSS y RP: responden adaptadores simulados sobre un registro ficticio y se rotulan SIMULADO',
      'Bufete, personas, expedientes y documentos de la demostración: son ficticios',
      'La modalidad «Ficha académica (demostración)» no es un trámite migratorio',
      'Una aprobación apoyada en resultados simulados solo se admite en un bufete de demostración y queda marcada',
    ],
  },
  {
    titulo: 'Integración pendiente',
    tono: 'warning',
    icono: 'plug',
    items: [
      'Conexión real con TE, CSS y RP: requiere acceso institucional autorizado y su contrato técnico',
      'SNM: no hay conexión. La presentación se hace fuera del portal y aquí solo se registra a mano',
      'Correo electrónico: el portal no envía mensajes; los enlaces de invitación y recuperación se entregan a mano',
      'Antivirus ClamAV: el conector existe, pero en la versión publicada no está activo; los archivos pasan por un análisis propio básico',
    ],
  },
  {
    titulo: 'Trabajo futuro',
    tono: 'neutral',
    icono: 'clock',
    items: [
      'Licencia, pagos y acceso excepcional de soporte: las pantallas están reservadas y todavía no funcionan',
      'Exportación de informes en PDF',
      'Requisitos y plazos de cada trámite: siguen marcados «A validar» hasta contrastarlos con la ficha oficial vigente',
      'Publicar las modalidades de ampliación con su fuente oficial',
    ],
  },
];

export function render() {
  return h`<div class="view__inner">
    <header class="view-head">
      <div class="view-head__txt">
        <span class="eyebrow">Transparencia</span>
        <h1 tabindex="-1" data-testid="titulo-vista">Alcance y estado</h1>
        <p class="text-2">Qué se puede usar hoy, qué se simula, qué depende de terceros y qué queda para después.</p>
      </div>
    </header>
    <div class="alcance">
      ${GRUPOS.map(
        (
          g,
        ) => h`<section class="panel alcance__grupo" data-tono="${g.tono}" aria-labelledby="h-al-${g.tono}">
          <div class="panel__head"><span class="alcance__titulo"><span class="ico-chip" data-tone="${g.tono}">${icono(g.icono, 'i--sm')}</span><h2 id="h-al-${g.tono}">${g.titulo}</h2></span><span class="count">${g.items.length}</span></div>
          <ul class="alcance__lista">${g.items.map((i) => h`<li>${icono('check', 'i--sm')}<span>${i}</span></li>`)}</ul>
        </section>`,
      )}
    </div>
  </div>`;
}

export function iniciar() {}
