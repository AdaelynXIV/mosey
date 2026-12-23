// Goes from an AMP page to the page it was made from.
(() => {
  const root = document.documentElement;
  if (window.top !== window || !(root.hasAttribute('amp') || root.hasAttribute('⚡'))) return;
  const link = document.querySelector('link[rel="canonical"][href]');
  if (!link || !/^https?:$/.test(new URL(link.href).protocol)) return;
  const plain = (url) => url.split('#')[0];
  if (plain(link.href) === plain(location.href)) return;
  try {
    // Some sites send phones straight back to AMP. Once is enough.
    const key = 'searchAmp ' + plain(link.href);
    if (sessionStorage.getItem(key)) return;
    sessionStorage.setItem(key, '1');
  } catch (e) {
    return;
  }
  location.replace(link.href);
})();
