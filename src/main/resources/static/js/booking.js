// Customer booking page: shows one step at a time, loads free times, keeps the summary line current,
// checks the form before sending.
(() => {
  const form = document.getElementById('booking');
  if (!form) return;

  const host = document.getElementById('slots');
  const summary = document.getElementById('summary');
  const submit = form.querySelector('button[type="submit"]');
  const submitLabel = submit.querySelector('[data-label]');
  const idleText = submitLabel.textContent;
  const reduceMotion = window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  let request = 0;
  let controller = null;

  const checked = (name) => form.querySelector(`input[name="${name}"]:checked`);
  const step = (name) => form.querySelector(`[data-step="${name}"]`);

  // Each step shows up once the one before it is answered: service, day, time, then name and phone.
  // A step that has appeared stays, so going back to change an answer never hides what was typed.
  const shown = new Set(['service']);

  function showSteps(scroll) {
    const service = checked('serviceId');
    const day = checked('date');
    const time = checked('time');
    const typed = form.elements.name.value || form.elements.phone.value;
    const wanted = {
      day: service,
      time: service && day,
      details: (service && day && time) || typed,
      send: (service && day && time) || typed,
    };
    let newest = null;
    Object.entries(wanted).forEach(([name, ready]) => {
      if (ready && !shown.has(name)) {
        shown.add(name);
        if (name !== 'send') newest = step(name);
      }
      step(name).hidden = !shown.has(name);
    });
    if (scroll && newest) {
      newest.scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'nearest' });
    }
  }
  const errorSlot = (field) => form.querySelector(`[data-error-for="${field}"]`);

  function setError(field, message) {
    const slot = errorSlot(field);
    slot.textContent = message || '';
    slot.hidden = !message;
    const input = form.querySelector(`#${field}`);
    if (input) {
      if (message) input.setAttribute('aria-invalid', 'true');
      else input.removeAttribute('aria-invalid');
    }
  }

  function nameProblem() {
    const length = form.elements.name.value.trim().length;
    return length < 2 || length > 40 ? 'כתבו שם באורך 2 עד 40 תווים.' : '';
  }

  function phoneProblem() {
    let digits = form.elements.phone.value.replace(/[\s()-]/g, '');
    if (digits.startsWith('+972')) digits = '0' + digits.slice(4);
    else if (digits.startsWith('972')) digits = '0' + digits.slice(3);
    return /^05\d{8}$/.test(digits) ? '' : 'כתבו מספר נייד ישראלי, למשל 050-1234567.';
  }

  function updateSummary() {
    const service = checked('serviceId');
    const day = checked('date');
    const time = checked('time');
    const missing = [];
    if (!service) missing.push('שירות');
    if (!day) missing.push('יום');
    if (!time) missing.push('שעה');

    if (missing.length === 0) {
      summary.textContent = `${service.dataset.label}, ${day.dataset.label}, בשעה ${time.value}`;
      summary.classList.add('is-ready');
    } else {
      const list = missing.length > 1
        ? `${missing.slice(0, -1).join(', ')} ו${missing[missing.length - 1]}`
        : missing[0];
      summary.textContent = `בחרו ${list}`;
      summary.classList.remove('is-ready');
    }
  }

  async function loadSlots() {
    const service = checked('serviceId');
    const day = checked('date');
    if (!service || !day) return;

    const previous = checked('time')?.value;
    const mine = ++request;
    controller?.abort();
    controller = new AbortController();
    host.setAttribute('aria-busy', 'true');
    const dim = setTimeout(() => host.classList.add('is-loading'), 150);

    try {
      const query = new URLSearchParams({ serviceId: service.value, date: day.value });
      const response = await fetch(`${form.dataset.slotsUrl}?${query}`, { signal: controller.signal });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      const html = await response.text();
      if (mine !== request) return;
      host.innerHTML = html;
      // Keep the chosen time when it is still free for the new service or day.
      const same = previous && host.querySelector(`input[name="time"][value="${previous}"]`);
      if (same) same.checked = true;
      setError('time', '');
    } catch (error) {
      if (error.name === 'AbortError' || mine !== request) return;
      host.innerHTML = '<p class="hint is-problem">לא הצלחנו לטעון את השעות. '
        + '<button type="button" class="link" data-retry>לנסות שוב</button></p>';
    } finally {
      clearTimeout(dim);
      if (mine === request) {
        host.classList.remove('is-loading');
        host.removeAttribute('aria-busy');
        updateSummary();
        showSteps(false);
      }
    }
  }

  form.addEventListener('change', (event) => {
    const { name } = event.target;
    if (name === 'serviceId') setError('service', '');
    if (name === 'date') setError('date', '');
    if (name === 'time') setError('time', '');
    if (name === 'serviceId' || name === 'date') loadSlots();
    updateSummary();
    showSteps(true);
  });

  host.addEventListener('click', (event) => {
    if (event.target.closest('[data-retry]')) loadSlots();
  });

  // Check name and phone when the customer leaves the field, and clear the message once fixed.
  form.elements.name.addEventListener('blur', () => {
    if (form.elements.name.value.trim()) setError('name', nameProblem());
  });
  form.elements.phone.addEventListener('blur', () => {
    if (form.elements.phone.value.trim()) setError('phone', phoneProblem());
  });
  form.elements.name.addEventListener('input', () => {
    if (!errorSlot('name').hidden && !nameProblem()) setError('name', '');
  });
  form.elements.phone.addEventListener('input', () => {
    if (!errorSlot('phone').hidden && !phoneProblem()) setError('phone', '');
  });

  form.addEventListener('submit', (event) => {
    const problems = [
      ['service', checked('serviceId') ? '' : 'בחרו שירות.'],
      ['date', checked('date') ? '' : 'בחרו יום.'],
      ['time', checked('time') ? '' : 'בחרו שעה.'],
      ['name', nameProblem()],
      ['phone', phoneProblem()],
    ];
    problems.forEach(([field, message]) => setError(field, message));

    const first = problems.find(([, message]) => message);
    if (first) {
      event.preventDefault();
      const slot = errorSlot(first[0]);
      const input = form.querySelector(`#${first[0]}`);
      if (input) input.focus({ preventScroll: true });
      slot.closest('.step').scrollIntoView({ behavior: reduceMotion ? 'auto' : 'smooth', block: 'start' });
      return;
    }
    submit.disabled = true;
    submitLabel.textContent = submit.dataset.busyText;
  });

  // Coming back with the browser's Back button restores the page from cache with the button still busy.
  window.addEventListener('pageshow', () => {
    submit.disabled = false;
    submitLabel.textContent = idleText;
    updateSummary();
    showSteps(false);
  });

  showSteps(false);
  checked('date')?.closest('.day').scrollIntoView({ block: 'nearest', inline: 'center' });
  updateSummary();
})();
