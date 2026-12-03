import { describe, expect, it } from 'vitest';
import { BARRA_INFERIOR, RUTAS, resolverRuta, rutaDeMenu } from './rutas.js';

describe('rutas del portal', () => {
  it('resuelve las rutas estaticas y las dinamicas', () => {
    expect(resolverRuta('/app')?.ruta.id).toBe('P01');
    expect(resolverRuta('/app/clientes')?.ruta.id).toBe('P02');
    expect(resolverRuta('/app/clientes/nuevo')?.ruta.id).toBe('P03');
    expect(resolverRuta('/app/clientes/abc-123')?.ruta.id).toBe('P04');
    expect(resolverRuta('/app/clientes/abc-123/editar')?.ruta.id).toBe('P03');
    expect(resolverRuta('/app/expedientes/xyz')?.ruta.id).toBe('P06');
    expect(resolverRuta('/app/expedientes/xyz/formulario')?.ruta.id).toBe('P07');
    expect(resolverRuta('/app/proveedor/catalogo/versiones')?.ruta.id).toBe('P24');
  });

  it('extrae parametros y tolera la barra final', () => {
    const r = resolverRuta('/app/clientes/42/');
    expect(r?.ruta.id).toBe('P04');
    expect(r?.parametros).toEqual(['42']);
  });

  it('devuelve null para rutas desconocidas', () => {
    expect(resolverRuta('/app/no-existe')).toBeNull();
    expect(resolverRuta('/otra')).toBeNull();
  });

  it('cubre las 24 pantallas P01-P24 del plan', () => {
    const ids = new Set(RUTAS.map((r) => r.id));
    // P09, P11 y P14 son pestanas de P06/P04 y se describen en sus tabs
    const pestanas = new Set(
      RUTAS.flatMap((r) => (r.tabs ?? []).map((t) => t.pantalla)).filter(Boolean),
    );
    for (let i = 1; i <= 24; i++) {
      const id = `P${String(i).padStart(2, '0')}`;
      expect(ids.has(id) || pestanas.has(id), id).toBe(true);
    }
  });

  it('resalta el padre del menu en subrutas', () => {
    const { ruta } = resolverRuta('/app/clientes/9');
    expect(rutaDeMenu(ruta, '/app/clientes/9')).toBe('/app/clientes');
  });

  it('la barra inferior apunta a rutas de menu existentes', () => {
    for (const p of BARRA_INFERIOR) expect(RUTAS.some((r) => r.patron === p && r.grupo)).toBe(true);
  });
});
