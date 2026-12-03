(function () {
  var d = document.documentElement;
  d.classList.add('js');
  try {
    var m = localStorage.getItem('tm-movimiento');
    if (m === 'reduce' || m === 'full') d.setAttribute('data-motion', m);
  } catch (e) {
    /* sin almacenamiento */
  }
})();
