const el = id => document.getElementById(id);
let busy = false;
async function refresh() {
  try {
    const response = await fetch('api/status', {cache:'no-store'});
    if (!response.ok) throw new Error();
    const status = await response.json();
    el('app').textContent = status.application;
    el('db').textContent = status.database;
    el('appDot').className = 'ok';
    el('dbDot').className = status.database === 'Connected' ? 'ok' : 'bad';
    el('last').textContent = status.last;
    el('release').textContent = 'Release ' + status.release + (status.release === status.warRelease ? '' : ' · WAR ' + status.warRelease);
    el('history').replaceChildren(...status.activity.map(text => {
      const row = document.createElement('li');
      row.textContent = text;
      return row;
    }));
  } catch {
    el('app').textContent = 'Unavailable';
    el('db').textContent = 'Unknown';
    el('appDot').className = el('dbDot').className = 'bad';
  }
}
async function poll() {
  if (!busy) await refresh();
  setTimeout(poll, 4000);
}
document.querySelectorAll('button').forEach(button => button.addEventListener('click', async () => {
  if (busy) return;
  if (button.dataset.op === 'delete' && !confirm('Delete all regular files directly inside the configured log directory?')) return;
  busy = true;
  const buttons = document.querySelectorAll('button');
  buttons.forEach(b => b.disabled = true);
  el('result').textContent = button.textContent + '…';
  try {
    const response = await fetch('api/' + button.dataset.op, {method:'POST',headers:{'X-Lab-Action':'1'}});
    el('result').textContent = (await response.json()).message;
  } catch { el('result').textContent = 'Response unavailable. Check Activity before retrying.'; }
  await refresh();
  busy = false;
  buttons.forEach(b => b.disabled = false);
}));
poll();
