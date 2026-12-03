import { describe, expect, it } from 'vitest';
import { ApiError, leerCookie, normalizarError, textoEspera } from './api.js';

const cab = (mapa = {}) => ({ get: (n) => mapa[n] ?? null });

describe('api', () => {
  it('lee cookies sin confundir prefijos ni valores con "="', () => {
    const c = 'a=1; XSRF-TOKEN=abc%3D%3D; XSRF-TOKEN-X=zzz';
    expect(leerCookie('XSRF-TOKEN', c)).toBe('abc==');
    expect(leerCookie('no', c)).toBeNull();
    expect(leerCookie('x', '')).toBeNull();
  });

  it('normaliza ProblemDetail con campos, correlacion y Retry-After', () => {
    const e = normalizarError(
      429,
      {
        title: 't',
        detail: 'Demasiados intentos',
        codigo: 'INTENTOS_EXCEDIDOS',
        correlacion: 'c1',
      },
      cab({ 'Retry-After': '900' }),
    );
    expect(e).toBeInstanceOf(ApiError);
    expect(e.codigo).toBe('INTENTOS_EXCEDIDOS');
    expect(e.retryAfter).toBe(900);
    expect(e.correlacion).toBe('c1');
    expect(e.message).toBe('Demasiados intentos');
  });

  it('conserva propiedades extra (revisionVigente) y tolera cuerpo vacio', () => {
    const e = normalizarError(409, { codigo: 'CONFLICTO_REVISION', revisionVigente: 7 }, cab());
    expect(e.extra.revisionVigente).toBe(7);
    const v = normalizarError(500, null, cab({ 'X-Correlacion': 'zz' }));
    expect(v.codigo).toBe('ERROR');
    expect(v.correlacion).toBe('zz');
  });

  it('formatea esperas', () => {
    expect(textoEspera(40)).toBe('40 s');
    expect(textoEspera(900)).toBe('15 min');
  });
});
