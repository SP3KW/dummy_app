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
    el('release').textContent = 'Release ' + status.release + (status.release === status.warRelease ? '' : ' · WAR ' + status.warRelease);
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
function showRecords(op, page, append) {
  const panel = el(op + '-panel');
  const body = panel.querySelector('tbody');
  if (!append) body.replaceChildren();
  const columns = op === 'alerts' ? ['id', 'message'] : ['id', 'batch_id', 'payload', 'expires_at'];
  for (const record of page.rows) {
    const row = body.insertRow();
    for (const key of columns) row.insertCell().textContent = record[key];
  }
  panel.hidden = false;
  panel.querySelector('p').textContent = body.rows.length + ' displayed · ' + page.total + ' currently in database';
  const more = panel.querySelector('[data-more]');
  more.hidden = page.next === null;
  more.dataset.after = page.next ?? '';
  if (!append) panel.scrollIntoView({block:'nearest'});
}
document.querySelectorAll('button').forEach(button => button.addEventListener('click', async () => {
  if (busy) return;
  if (button.dataset.op === 'delete' && !confirm('Delete all regular files directly inside the configured log directory?')) return;
  const deletes = {'delete-alerts':'alerts', 'delete-workload':'analyze-workload'};
  const cleared = deletes[button.dataset.op];
  if (cleared && !confirm('Clear all rows from public.' + button.dataset.op.slice(7) + '?')) return;
  busy = true;
  ++revision;
  const display = text => {
    el('result').textContent = text;
    const card = el(button.dataset.op + 'Result');
    if (card) card.textContent = text;
  };
  const buttons = document.querySelectorAll('button');
  buttons.forEach(b => b.disabled = true);
  el('result').textContent = button.textContent + '…';
  try {
    const append = button.hasAttribute('data-more');
    const suffix = append ? '?after=' + encodeURIComponent(button.dataset.after) : '';
    const response = await fetch('api/' + button.dataset.op + suffix, {method:'POST',headers:{'X-Lab-Action':'1'}});
    const data = await response.json();
    display(data.message);
    if (response.ok && cleared && !el(cleared + '-panel').hidden)
      showRecords(cleared, {rows:[], total:0, next:null}, false);
    if (response.ok && Array.isArray(data.rows)) showRecords(button.dataset.op, data, append);
  } catch { display('Response unavailable. Check Activity before retrying.'); }
  await refresh();
  busy = false;
  buttons.forEach(b => b.disabled = false);
}));
poll();
