import { describe, expect, it } from 'vitest';
import { fijarSesion, nivel, puede, textoRoles, tieneRol } from './sesion.js';

describe('sesion y permisos', () => {
  fijarSesion({
    tipo: 'MIEMBRO',
    roles: ['ABOGADO', 'REVISOR'],
    permisos: {
      CONSULTAR_CARTERA: 'P',
      REVISAR_APROBAR: 'C',
      REPORTES: 'A',
      PREPARAR_BORRADOR: 'R',
    },
  });

  it('lee niveles y asume N si no figura', () => {
    expect(nivel('CONSULTAR_CARTERA')).toBe('P');
    expect(nivel('GESTIONAR_EQUIPO')).toBe('N');
  });

  it('P, C y A conceden; R y N no; el minimo P exige pleno', () => {
    expect(puede('REVISAR_APROBAR')).toBe(true);
    expect(puede('REPORTES')).toBe(true);
    expect(puede('PREPARAR_BORRADOR')).toBe(false);
    expect(puede('GESTIONAR_EQUIPO')).toBe(false);
    expect(puede('REVISAR_APROBAR', 'P')).toBe(false);
    expect(puede('CONSULTAR_CARTERA', 'P')).toBe(true);
  });

  it('describe los roles', () => {
    expect(tieneRol('REVISOR')).toBe(true);
    expect(tieneRol('ADMINISTRADOR')).toBe(false);
    expect(textoRoles()).toBe('Abogado · Revisor');
  });
});
