import { describe, expect, it } from 'vitest';
import { escaparHtml, estatico, h, html, montar } from './html.js';

describe('html', () => {
  it('escapa caracteres peligrosos', () => {
    expect(escaparHtml('<img src=x onerror="a()">&\'')).toBe(
      '&lt;img src=x onerror=&quot;a()&quot;&gt;&amp;&#39;',
    );
  });

  it('escapa automaticamente los valores interpolados', () => {
    const nombre = '<script>alert(1)</script>';
    expect(html`<p>${nombre}</p>`).toBe('<p>&lt;script&gt;alert(1)&lt;/script&gt;</p>');
  });

  it('trata null y undefined como cadena vacia', () => {
    expect(html`<b>${null}${undefined}</b>`).toBe('<b></b>');
  });
});

describe('h (fragmentos componibles)', () => {
  it('escapa datos pero no vuelve a escapar fragmentos anidados', () => {
    const dato = '<b onclick="x()">Ana</b>';
    const hijo = h`<li>${dato}</li>`;
    expect(String(h`<ul>${hijo}</ul>`)).toBe(
      '<ul><li>&lt;b onclick=&quot;x()&quot;&gt;Ana&lt;/b&gt;</li></ul>',
    );
  });

  it('une listas de fragmentos y descarta null, undefined y false', () => {
    const items = ['a', 'b'].map((x) => h`<i>${x}</i>`);
    expect(String(h`${items}${null}${false}${undefined}`)).toBe('<i>a</i><i>b</i>');
  });

  it('estatico no escapa literales del codigo', () => {
    expect(String(h`${estatico('<svg></svg>')}`)).toBe('<svg></svg>');
  });

  it('montar rechaza cadenas sin marcar', () => {
    expect(() => montar({}, '<img>')).toThrow(TypeError);
  });
});
