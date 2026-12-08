const el = id => document.getElementById(id);
let busy = false;
let revision = 0;
async function refresh() {
  const version = ++revision;
  try {
    const response = await fetch('api/status', {cache:'no-store'});
    if (!response.ok) throw new Error();
    const status = await response.json();
    if (version !== revision) return;
    el('alertsResult').textContent = status.alertResult || '';
    el('workloadResult').textContent = [status.workloadResult, status.maintenanceError].filter(Boolean).join(' · ');
    el('app').textContent = status.application;
    el('db').textContent = status.database;
    el('appDot').className = 'ok';
    el('dbDot').className = status.database === 'Connected' ? 'ok' : 'bad';
    el('last').textContent = status.last;
    el('release').textContent = 'Release ' + status.release + (status.release === status.warRelease ? '' : ' Â· WAR ' + status.warRelease);
    el('history').replaceChildren(...status.activity.map(text => {
      const row = document.createElement('li');
      row.textContent = text;
      return row;
    }));
  } catch {
    if (version !== revision) return;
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
  ++revision;
  const display = text => {
    el('result').textContent = text;
    const card = el(button.dataset.op + 'Result');
    if (card) card.textContent = text;
  };
  const buttons = document.querySelectorAll('button');
  buttons.forEach(b => b.disabled = true);
  el('result').textContent = button.textContent + 'â€¦';
  try {
    const response = await fetch('api/' + button.dataset.op, {method:'POST',headers:{'X-Lab-Action':'1'}});
    display((await response.json()).message);
  } catch { display('Response unavailable. Check Activity before retrying.'); }
  await refresh();
  busy = false;
  buttons.forEach(b => b.disabled = false);
}));
poll();
