// Sets the chosen theme (light, dark or the system's) before the page is drawn, so that it does not flash in the
// other one; src/lib/theme.ts keeps it up to date afterwards. A script of its own, as the CSP allows no inline one.
(function () {
  var choice = null;
  try {
    choice = window.localStorage.getItem('bestnode-theme');
  } catch (e) {
    // no storage: follow the system
  }
  var dark = choice === 'dark' || (choice !== 'light' && window.matchMedia('(prefers-color-scheme: dark)').matches);
  document.documentElement.dataset.theme = dark ? 'dark' : 'light';
  document.documentElement.style.colorScheme = dark ? 'dark' : 'light';
})();
