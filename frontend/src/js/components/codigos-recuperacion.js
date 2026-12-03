// HU-165/166: presentación de los códigos de recuperación (se muestran una sola vez) y del QR de activación.
import { h } from '../core/html.js';
import { icono } from '../core/iconos.js';

/** QR y clave escrita para registrar la cuenta en la app autenticadora. */
export function bloqueQr({ qr, secreto }) {
  return h`<div class="qr-2fa">
    <img src="${qr}" width="200" height="200" alt="Código QR para tu aplicación de autenticación" data-testid="2fa-qr" />
    <p class="text-3">¿No puedes escanearlo? Escribe esta clave en tu aplicación:</p>
    <code class="qr-2fa__clave" data-testid="2fa-secreto">${secreto.replace(/(.{4})/g, '$1 ').trim()}</code>
  </div>`;
}

/** Lista de códigos con botones para copiarlos o descargarlos. */
export function bloqueCodigos(codigos) {
  return h`<div class="codigos-2fa" data-codigos="${codigos.join(' ')}">
    <ul class="codigos-2fa__lista" data-testid="2fa-codigos">${codigos.map((c) => h`<li><code>${c}</code></li>`)}</ul>
    <div class="codigos-2fa__acciones">
      <button class="btn btn--secondary btn--sm" type="button" data-copiar-codigos>${icono('copy', 'i--sm')}Copiar</button>
      <button class="btn btn--secondary btn--sm" type="button" data-descargar-codigos>${icono('download', 'i--sm')}Descargar</button>
      <span class="text-3" data-codigos-aviso aria-live="polite"></span>
    </div>
    <p class="text-3">Cada código sirve una sola vez. Guárdalos fuera de este equipo: no volverán a mostrarse.</p>
  </div>`;
}

/** Atiende Copiar y Descargar dentro de {@code raiz} (delegación). */
export function iniciarCodigos(raiz) {
  raiz.addEventListener('click', async (e) => {
    const boton =
      e.target instanceof Element
        ? e.target.closest('[data-copiar-codigos], [data-descargar-codigos]')
        : null;
    const caja = boton?.closest('[data-codigos]');
    if (!boton || !caja) return;
    const texto = caja.dataset.codigos.split(' ').join('\n');
    const aviso = caja.querySelector('[data-codigos-aviso]');
    if (boton.hasAttribute('data-copiar-codigos')) {
      try {
        await navigator.clipboard.writeText(texto);
        aviso.textContent = 'Copiados.';
      } catch {
        aviso.textContent = 'No se pudo copiar: selecciónalos a mano.';
      }
      return;
    }
    const enlace = document.createElement('a');
    const url = URL.createObjectURL(new Blob([`${texto}\n`], { type: 'text/plain' }));
    enlace.href = url;
    enlace.download = 'codigos-de-recuperacion.txt';
    document.body.append(enlace);
    enlace.click();
    enlace.remove();
    setTimeout(() => URL.revokeObjectURL(url), 4000);
    aviso.textContent = 'Descargados.';
  });
}
