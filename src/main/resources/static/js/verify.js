// Code page: keeps the field to digits and sends the form as soon as all six are in.
(() => {
  const form = document.getElementById('verify');
  if (!form) return;

  const input = form.elements.code;
  const submit = form.querySelector('button[type="submit"]');
  const label = submit.querySelector('[data-label]');
  const idleText = label.textContent;

  input.addEventListener('input', () => {
    input.value = input.value.replace(/\D/g, '').slice(0, 6);
    if (input.value.length === 6) form.requestSubmit();
  });

  form.addEventListener('submit', () => {
    submit.disabled = true;
    label.textContent = submit.dataset.busyText;
  });

  // Coming back with the browser's Back button restores the page with the button still busy.
  window.addEventListener('pageshow', () => {
    submit.disabled = false;
    label.textContent = idleText;
  });
})();
