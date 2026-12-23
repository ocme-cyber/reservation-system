'use strict';
const el = id => document.getElementById(id);
const message = (text, error = false) => {
  el('status').textContent = text;
  el('status').className = error ? 'error' : '';
};
async function api(path, method = 'GET', data, headers = {}) {
  const response = await fetch('/api' + path, {
    method, headers: {'Content-Type': 'application/json', ...headers}, body: JSON.stringify(data)
  });
  if (response.status === 204) return;
  const result = await response.json();
  if (!response.ok) throw Error(result.detail || result.title || String(response.status));
  return result;
}
function action(id, event, handler) {
  el(id).addEventListener(event, async e => {
    e.preventDefault();
    const btn = e.submitter || (event === 'click' ? e.currentTarget : null);
    if (btn) btn.disabled = true;
    message('');
    try { await handler(); } catch (err) { message(err.message, true); }
    finally { if (btn) btn.disabled = false; }
  });
}
function options(id, values, label) {
  const input = el(id), old = input.value;
  input.replaceChildren(...values.map(x => new Option(label(x), x.id)));
  if (values.some(x => String(x.id) === old)) input.value = old;
}
function rows(id, values, render, empty) {
  const list = el(id);
  list.replaceChildren();
  if (!values.length) list.textContent = empty;
  for (const value of values) {
    const [left, right, handler] = render(value);
    const row = document.createElement('div');
    row.className = 'row';
    const text = document.createElement('span');
    text.textContent = left;
    const extra = document.createElement(handler ? 'button' : 'strong');
    extra.textContent = right;
    if (handler) {
      extra.className = 'alt';
      extra.onclick = async () => {
        extra.disabled = true;
        try { await handler(); } catch (err) { message(err.message, true); }
        finally { extra.disabled = false; }
      };
    }
    row.append(text, extra);
    list.append(row);
  }
}
const local = date => new Date(date.getTime() - date.getTimezoneOffset()*60000).toISOString().slice(0,16);
const when = date => new Date(date).toLocaleString('ru-RU', {dateStyle:'short', timeStyle:'short'});
const time = id => new Date(el(id).value).toISOString();
const next = Math.ceil(Date.now()/3600000)*3600000;
el('start').value = local(new Date(next));
el('end').value = local(new Date(next+3600000));
function clearSlots() { el('slots').textContent = 'Укажите период в форме и проверьте доступность.'; }
for (const id of ['item','start','end']) action(id,'change',clearSlots);
async function refresh() {
  clearSlots();
  const items = await api('/resources');
  options('item',items,x => x.name);
  const names = new Map(items.map(x => [x.id,x.name]));
  rows('list',await api('/reservations'),x => [
    names.get(x.resourceId)+' · '+x.owner+'\n'+when(x.from)+' — '+when(x.to),
    'Отменить',async () => {
      if (!confirm('Отменить бронь для '+x.owner+'?')) return;
      await api('/reservations/'+x.id,'DELETE');
      await refresh();
      message('Бронь отменена.');
    }
  ],'Бронирований пока нет.');
}
action('resource','submit',async () => {
  const item = await api('/resources','POST',{name:el('name').value,kind:el('kind').value});
  el('resource').reset();
  await refresh();
  el('item').value = item.id;
  message('Ресурс добавлен.');
});
action('find','click',async () => {
  if (!el('item').value) throw Error('Сначала добавьте ресурс.');
  const query = new URLSearchParams({from:time('start'),to:time('end')});
  const slots = await api('/resources/'+el('item').value+'/availability?'+query);
  rows('slots',slots,s => [when(s.from)+' — '+when(s.to),'Выбрать',() => {
    el('start').value = local(new Date(s.from));
    el('end').value = local(new Date(s.to));
    el('owner').focus();
  }],'В этом интервале свободного времени нет.');
});
action('booking','submit',async () => {
  await api('/reservations','POST',{resourceId:Number(el('item').value),owner:el('owner').value,
    from:time('start'),to:time('end')});
  await refresh();
  message('Бронь создана.');
});
refresh().catch(err => message(err.message, true));
