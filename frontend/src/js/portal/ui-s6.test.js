import { describe, expect, it } from 'vitest';
import { contar } from '../core/format.js';
import { repartir } from '../motion/reveal.js';
import { hayCambiosRetenidos, ponerGuardia } from './guardia.js';
import { debeVaciar, retieneCambios } from './pestanas/formulario.js';
import { estadoActuar } from './pestanas/seguimiento.js';

describe('S6-UI · fase 1', () => {
  it('cuenta en singular y plural sin «(s)»', () => {
    expect(contar(1, 'cliente activo', 'clientes activos')).toBe('1 cliente activo');
    expect(contar(0, 'pendiente', 'pendientes')).toBe('0 pendientes');
    expect(contar(14, 'cliente activo', 'clientes activos')).toBe('14 clientes activos');
  });

  it('con poder vigente en borrador no dice «sin poder»', () => {
    expect(estadoActuar(true, false).texto).not.toMatch(/sin poder/i);
    expect(estadoActuar(true, false).tono).toBe('neutral');
    expect(estadoActuar(false, false).tono).toBe('danger');
    expect(estadoActuar(true, true).tono).toBe('success');
  });

  it('al salir del formulario vacía lo pendiente y retiene lo que no se puede guardar', () => {
    const errores = new Map();
    expect(debeVaciar({ estado: 'sucio', guardando: false, erroresLocales: errores })).toBe(true);
    expect(debeVaciar({ estado: 'sucio', guardando: true, erroresLocales: errores })).toBe(false);
    expect(debeVaciar({ estado: 'limpio', guardando: false, erroresLocales: errores })).toBe(false);
    expect(
      debeVaciar({ estado: 'sucio', guardando: false, erroresLocales: new Map([['x', 'mal']]) }),
    ).toBe(false);
    expect(retieneCambios({ estado: 'invalido' })).toBe(true);
    expect(retieneCambios({ estado: 'conflicto' })).toBe(true);
    expect(retieneCambios({ estado: 'sucio' })).toBe(false);
  });

  it('la guardia solo retiene mientras la vista lo pide', () => {
    expect(hayCambiosRetenidos()).toBe(false);
    const quitar = ponerGuardia(() => false);
    expect(hayCambiosRetenidos()).toBe(true);
    quitar();
    expect(hayCambiosRetenidos()).toBe(false);
  });

  it('el reveal nunca arma lo que ya está a la vista', () => {
    const el = (top) => ({ getBoundingClientRect: () => ({ top }) });
    const arriba = el(100);
    const abajo = el(2000);
    const r = repartir([arriba, abajo], 800);
    expect(r.visibles).toEqual([arriba]);
    expect(r.abajo).toEqual([abajo]);
  });
});
