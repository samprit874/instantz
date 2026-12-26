const form = document.querySelector('#download-form');
const input = document.querySelector('#url');
const status = document.querySelector('#status');
const results = document.querySelector('#results');
const items = document.querySelector('#items');
const submit = document.querySelector('#submit');

function message(text, error = false) {
  status.textContent = text;
  status.classList.toggle('error', error);
}

document.querySelector('#paste').addEventListener('click', async () => {
  try {
    input.value = (await navigator.clipboard.readText()).trim();
    message('');
    input.focus();
  } catch {
    message('Clipboard access was unavailable. Paste the link into the URL field.', true);
    input.focus();
  }
});

form.addEventListener('submit', async (event) => {
  event.preventDefault();
  results.hidden = true;
  items.replaceChildren();
  submit.disabled = true;
  message('Looking for public media…');
  try {
    const response = await fetch('/api/resolve', {
      method: 'POST',
      headers: {'Content-Type': 'application/json'},
      body: JSON.stringify({url: input.value.trim()})
    });
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || 'Could not resolve this link.');
    data.items.forEach((item, index) => {
      const row = document.createElement('div');
      row.className = 'result';
      const label = document.createElement('span');
      label.textContent = (item.type === 'video' ? 'Video' : 'Image') + ' ' + (index + 1);
      const link = document.createElement('a');
      link.className = 'download';
      link.href = item.download;
      link.textContent = 'Download ↓';
      row.append(label, link);
      items.append(row);
    });
    results.hidden = false;
    message('Found ' + data.items.length + ' available media item(s).');
  } catch (error) {
    message(error.message || 'Something went wrong.', true);
  } finally {
    submit.disabled = false;
  }
});
