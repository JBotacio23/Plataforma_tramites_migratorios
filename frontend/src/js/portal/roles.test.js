import { describe, expect, it } from 'vitest';
import { alternarRol, errorDeRoles } from './roles.js';

describe('roles del equipo', () => {
  it('Asistente y Auditor van solos', () => {
    expect(alternarRol(['ABOGADO', 'REVISOR'], 'ASISTENTE', true)).toEqual(['ASISTENTE']);
    expect(alternarRol(['AUDITOR'], 'ABOGADO', true)).toEqual(['ABOGADO']);
  });

  it('Revisor arrastra a Abogado y quitar Abogado quita Revisor', () => {
    expect(alternarRol([], 'REVISOR', true).sort()).toEqual(['ABOGADO', 'REVISOR']);
    expect(alternarRol(['ABOGADO', 'REVISOR'], 'ABOGADO', false)).toEqual([]);
    expect(alternarRol(['ABOGADO', 'REVISOR'], 'REVISOR', false)).toEqual(['ABOGADO']);
  });

  it('valida combinaciones', () => {
    expect(errorDeRoles([])).toMatch(/al menos/);
    expect(errorDeRoles(['REVISOR'])).toMatch(/Abogado/);
    expect(errorDeRoles(['ASISTENTE', 'ABOGADO'])).toMatch(/no se combinan/);
    expect(errorDeRoles(['ADMINISTRADOR', 'ABOGADO'])).toBeNull();
  });
});
