import { describe, expect, it } from 'vitest';
import { destinoSeguro, tokenDeEnlace } from './navegacion.js';

describe('navegacion', () => {
  it('acepta solo rutas internas del portal', () => {
    expect(destinoSeguro('/app/equipo')).toBe('/app/equipo');
    expect(destinoSeguro('/app?x=1')).toBe('/app?x=1');
    expect(destinoSeguro('https://malo.example/app')).toBe('/app');
    expect(destinoSeguro('//malo.example')).toBe('/app');
    expect(destinoSeguro('/app//malo.example')).toBe('/app');
    expect(destinoSeguro('/applicacion')).toBe('/app');
    expect(destinoSeguro('/app\\evil')).toBe('/app');
    expect(destinoSeguro(null)).toBe('/app');
  });

  it('extrae el token de la consulta o del camino', () => {
    expect(tokenDeEnlace('?token=abc', '/invitacion')).toBe('abc');
    expect(tokenDeEnlace('', '/invitacion/xyz')).toBe('xyz');
    expect(tokenDeEnlace('', '/invitacion')).toBe('');
  });
});
