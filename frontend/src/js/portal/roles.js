/**
 * Reglas de combinacion de roles del equipo (docs/api/F2-contrato.md, EQP-04/EQP-11).
 * ASISTENTE y AUDITOR van solos; REVISOR exige ABOGADO. El servidor las vuelve a validar (422 ROLES_INVALIDOS).
 */

export const ROLES_ASIGNABLES = [
  {
    rol: 'ADMINISTRADOR',
    texto: 'Gestiona el equipo, el perfil del bufete y consulta la auditoría.',
  },
  { rol: 'ABOGADO', texto: 'Prepara y presenta los trámites de sus clientes.' },
  { rol: 'REVISOR', texto: 'Revisa y aprueba casos asignados. Requiere ser Abogado.' },
  { rol: 'ASISTENTE', texto: 'Apoya con clientes y documentos delegados. Va solo.' },
  { rol: 'AUDITOR', texto: 'Consulta la auditoría y los indicadores. Va solo.' },
];

const SOLOS = ['ASISTENTE', 'AUDITOR'];

/**
 * Aplica el cambio de un rol manteniendo el conjunto coherente.
 * @param {string[]} actual roles marcados
 * @param {string} rol rol que cambia
 * @param {boolean} marcado nuevo estado
 * @returns {string[]}
 */
export function alternarRol(actual, rol, marcado) {
  const conjunto = new Set(actual);
  if (!marcado) {
    conjunto.delete(rol);
    if (rol === 'ABOGADO') conjunto.delete('REVISOR');
    return [...conjunto];
  }
  if (SOLOS.includes(rol)) return [rol];
  for (const solo of SOLOS) conjunto.delete(solo);
  conjunto.add(rol);
  if (rol === 'REVISOR') conjunto.add('ABOGADO');
  return [...conjunto];
}

/**
 * Mensaje de error de una combinacion invalida, o null si es valida.
 * @param {string[]} roles
 */
export function errorDeRoles(roles) {
  if (roles.length === 0) return 'Elige al menos un rol.';
  if (roles.some((r) => SOLOS.includes(r)) && roles.length > 1) {
    return 'Asistente y Auditor no se combinan con otros roles.';
  }
  if (roles.includes('REVISOR') && !roles.includes('ABOGADO')) {
    return 'El rol Revisor exige también el rol Abogado.';
  }
  return null;
}
