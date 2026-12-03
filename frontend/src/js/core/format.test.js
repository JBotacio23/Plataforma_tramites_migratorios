import { describe, expect, it } from 'vitest';
import { formatearEntero, formatearFecha, iniciales, truncar } from './format.js';
import { coincide, correo, fortalezaClave, longitudMinima, requerido } from './validate.js';

describe('format', () => {
  it('formatea enteros con separador de miles', () => {
    expect(formatearEntero(1234)).toMatch(/^1[^0-9]?234$/);
  });

  it('formatea fechas ISO y tolera vacios', () => {
    expect(formatearFecha('2026-03-05')).toMatch(/2026/);
    expect(formatearFecha(null)).toBe('—');
    expect(formatearFecha('no-es-fecha')).toBe('—');
  });

  it('calcula iniciales', () => {
    expect(iniciales('Ana María Pérez')).toBe('AP');
    expect(iniciales('  ')).toBe('?');
    expect(iniciales('Luz')).toBe('L');
    expect(iniciales('Abogado Tres (Revisor)')).toBe('AT');
    expect(iniciales('Abogado Uno Demo')).toBe('AU');
    expect(iniciales('Administración Demo')).toBe('A');
  });

  it('trunca con elipsis', () => {
    expect(truncar('abcdefghij', 5)).toBe('abcd…');
    expect(truncar('abc', 5)).toBe('abc');
  });
});

describe('validate', () => {
  it('requerido', () => {
    expect(requerido('  ')).not.toBeNull();
    expect(requerido('x')).toBeNull();
  });

  it('correo', () => {
    expect(correo('')).not.toBeNull();
    expect(correo('a@b')).not.toBeNull();
    expect(correo('abogado@bufete.com.pa')).toBeNull();
  });

  it('longitud minima y coincidencia', () => {
    expect(longitudMinima('abc', 8)).not.toBeNull();
    expect(longitudMinima('abcdefgh', 8)).toBeNull();
    expect(coincide('a', 'b')).not.toBeNull();
    expect(coincide('a', 'a')).toBeNull();
  });

  it('fortaleza de clave 0-4', () => {
    expect(fortalezaClave('')).toBe(0);
    expect(fortalezaClave('abc')).toBe(1);
    expect(fortalezaClave('Abcdefg1')).toBeGreaterThanOrEqual(2);
    expect(fortalezaClave('Correcto-Caballo-9!')).toBe(4);
  });
});

describe('formatearFechaHora y haceCuanto', () => {
  it('tolera valores vacios o invalidos', async () => {
    const { formatearFechaHora, haceCuanto } = await import('./format.js');
    expect(formatearFechaHora(null)).toBe('—');
    expect(formatearFechaHora('no-fecha')).toBe('—');
    expect(haceCuanto(null)).toBe('Nunca');
  });

  it('expresa el tiempo transcurrido', async () => {
    const { haceCuanto } = await import('./format.js');
    const ahora = Date.parse('2026-10-20T12:00:00Z');
    expect(haceCuanto('2026-10-20T11:59:50Z', ahora)).toBe('Ahora mismo');
    expect(haceCuanto('2026-10-20T11:30:00Z', ahora)).toBe('Hace 30 min');
    expect(haceCuanto('2026-10-20T07:00:00Z', ahora)).toBe('Hace 5 h');
    expect(haceCuanto('2026-10-18T12:00:00Z', ahora)).toBe('Hace 2 d');
  });
});
