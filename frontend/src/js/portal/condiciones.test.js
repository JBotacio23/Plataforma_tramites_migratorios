import { describe, expect, it } from 'vitest';
import { camposDe, evaluar } from './condiciones.js';

describe('condiciones del formulario', () => {
  const eq = { campo: 'opcion', op: 'EQ', valor: 'DEPOSITO' };

  it('evalua hojas EQ/NE/IN y vacios', () => {
    expect(evaluar(eq, { opcion: 'DEPOSITO' })).toBe(true);
    expect(evaluar(eq, { opcion: 'OTRA' })).toBe(false);
    expect(evaluar({ campo: 'a', op: 'NE', valor: 'x' }, {})).toBe(true);
    expect(evaluar({ campo: 'a', op: 'IN', valor: ['x', 'y'] }, { a: 'y' })).toBe(true);
    expect(evaluar({ campo: 'a', op: 'VACIO' }, { a: '' })).toBe(true);
    expect(evaluar({ campo: 'a', op: 'NO_VACIO' }, { a: ['z'] })).toBe(true);
  });

  it('compara numeros y fechas y combina condiciones', () => {
    expect(evaluar({ campo: 'n', op: 'GT', valor: 9 }, { n: '10' })).toBe(true);
    expect(evaluar({ campo: 'f', op: 'LT', valor: '2026-12-01' }, { f: '2026-10-01' })).toBe(true);
    expect(
      evaluar(
        { todos: [eq, { no: { campo: 'b', op: 'EQ', valor: true } }] },
        { opcion: 'DEPOSITO', b: false },
      ),
    ).toBe(true);
    expect(evaluar({ alguno: [eq, { campo: 'z', op: 'NO_VACIO' }] }, { z: 'a' })).toBe(true);
  });

  it('una condicion mal formada es falsa y se listan sus campos', () => {
    expect(evaluar({ op: 'RARO', campo: 'a' }, { a: 1 })).toBe(false);
    expect(evaluar(null, {})).toBe(false);
    expect([...camposDe({ todos: [eq, { no: { campo: 'b', op: 'VACIO' } }] })]).toEqual([
      'opcion',
      'b',
    ]);
  });
});
