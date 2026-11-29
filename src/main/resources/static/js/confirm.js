// Forms marked with data-confirm="question" ask through the shared <dialog id="confirm"> before sending.
(() => {
  const dialog = document.getElementById('confirm');
  if (!dialog || typeof dialog.showModal !== 'function') return;

  const text = dialog.querySelector('[data-text]');
  const yes = dialog.querySelector('[data-yes]');
  const no = dialog.querySelector('[data-no]');

  document.addEventListener('submit', (event) => {
    const form = event.target;
    if (!form.matches('form[data-confirm]') || form.dataset.confirmed) return;
    event.preventDefault();

    text.textContent = form.dataset.confirm;
    yes.textContent = form.dataset.yes || 'כן';
    no.textContent = form.dataset.no || 'לא';
    dialog.returnValue = '';
    dialog.showModal();
    no.focus();

    dialog.addEventListener('close', () => {
      if (dialog.returnValue === 'yes') {
        form.dataset.confirmed = 'true';
        form.submit();
      }
    }, { once: true });
  });
})();
