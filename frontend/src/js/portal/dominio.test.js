import { describe, expect, it } from 'vitest';
import {
  agruparPorFecha,
  describirVencimiento,
  diasEntre,
  estaAbierto,
  hoyPanama,
  posicionEnCiclo,
  semanasDelMes,
  sumarDias,
  ultimoDiaDelMes,
} from './dominio.js';

describe('fechas de negocio', () => {
  it('hoy se calcula en America/Panama (UTC-5)', () => {
    expect(hoyPanama(new Date('2026-10-21T03:30:00Z'))).toBe('2026-10-20');
    expect(hoyPanama(new Date('2026-10-21T05:30:00Z'))).toBe('2026-10-21');
  });

  it('cuenta y suma dias de calendario', () => {
    expect(diasEntre('2026-10-20', '2026-10-24')).toBe(4);
    expect(diasEntre('2026-10-24', '2026-10-20')).toBe(-4);
    expect(diasEntre('x', '2026-10-20')).toBeNull();
    expect(sumarDias('2026-10-30', 3)).toBe('2026-11-02');
  });

  it('describe vencimientos con tono segun urgencia', () => {
    const hoy = '2026-10-20';
    expect(describirVencimiento(undefined, false, hoy)).toBeNull();
    expect(describirVencimiento('2026-10-20', false, hoy)).toMatchObject({ texto: 'Vence hoy' });
    expect(describirVencimiento('2026-10-21', false, hoy)).toMatchObject({ texto: 'Vence mañana' });
    expect(describirVencimiento('2026-10-24', false, hoy)).toMatchObject({
      texto: 'Vence en 4 días',
      tono: 'warning',
    });
    expect(describirVencimiento('2026-11-20', false, hoy)).toMatchObject({ tono: 'info' });
    expect(describirVencimiento('2026-10-18', true, hoy)).toMatchObject({
      texto: 'Vencido hace 2 días',
      tono: 'danger',
    });
  });
});

describe('ciclo del expediente', () => {
  it('ubica la fase en el ciclo y separa el seguimiento', () => {
    expect(posicionEnCiclo('BORRADOR', 'NO_PRESENTADO').indice).toBe(0);
    expect(posicionEnCiclo('EN_REVISION_INTERNA', 'NO_PRESENTADO').indice).toBe(1);
    expect(posicionEnCiclo('REQUIERE_SUBSANACION', 'NO_PRESENTADO')).toMatchObject({
      indice: 1,
      subsanacion: true,
    });
    expect(posicionEnCiclo('LISTO_PARA_PRESENTAR', 'NO_PRESENTADO').indice).toBe(2);
    expect(posicionEnCiclo('LISTO_PARA_PRESENTAR', 'PRESENTADO')).toMatchObject({
      indice: 3,
      enSeguimiento: true,
    });
  });

  it('un caso resuelto o cerrado ya no esta abierto', () => {
    expect(estaAbierto('EN_TRAMITE')).toBe(true);
    expect(estaAbierto('CERRADO')).toBe(false);
    expect(estaAbierto('RESUELTO_FAVORABLE')).toBe(false);
  });
});

describe('calendario', () => {
  it('arma semanas desde el lunes', () => {
    const semanas = semanasDelMes(2026, 9); // octubre 2026 empieza en jueves
    expect(semanas[0].slice(0, 4)).toEqual([null, null, null, 1]);
    expect(semanas.flat().filter(Boolean)).toHaveLength(31);
    expect(semanas.every((s) => s.length === 7)).toBe(true);
    expect(ultimoDiaDelMes(2026, 1)).toBe('2026-02-28');
  });

  it('agrupa por fecha conservando el orden', () => {
    const g = agruparPorFecha([
      { fecha: 'a', n: 1 },
      { fecha: 'b', n: 2 },
      { fecha: 'a', n: 3 },
    ]);
    expect([...g.keys()]).toEqual(['a', 'b']);
    expect(g.get('a')).toHaveLength(2);
  });
});
