(function () {
  'use strict';
  const esc = (value) => String(value ?? '').replace(/[&<>"']/g, c => ({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;',"'":'&#39;'}[c]));
  let notes = [];
  let busy = false;
  function manage() { return ['副社长', '社长'].includes(currentUser?.role); }
  function render() {
    const page = document.getElementById('page-updates');
    const search = page.querySelector('[data-update-search]').value.trim().toLowerCase();
    const scope = page.querySelector('[data-update-scope]').value;
    const unread = page.querySelector('[data-update-unread]').checked;
    const visible = notes.filter(n => (!search || [n.title,n.version,n.content,n.source].join(' ').toLowerCase().includes(search)) &&
      (!scope || n.scope.includes(scope)) && (!unread || (!n.read && n.status === 'published')));
    page.querySelector('[data-update-list]').innerHTML = visible.map(n => `<article class="card update-entry">
      <div class="update-meta"><span class="tag tag-blue">${esc(n.version)}</span><span>${esc(n.scope)}</span><span>${esc(n.kind || '更新公告')}</span><span>${esc(n.status === 'draft' ? '草稿' : n.status === 'withdrawn' ? '已撤下' : n.read ? '已读' : '未读')}</span></div>
      <h3>${esc(n.title)}</h3><p class="update-date">${esc(n.date || '日期待核实')} · ${esc(n.date_note || '')}</p>
      <p class="update-content">${esc(n.content)}</p><details><summary>依据来源</summary><p class="update-content">${esc(n.source)}</p></details>
      <div class="update-actions">${n.status === 'published' && !n.read ? `<button class="btn btn-gray" data-read="${esc(n.id)}">标记已读</button>` : ''}
      ${currentUser?.role === '社长' ? `<button class="btn btn-primary" data-transition="${esc(n.id)}" data-status="${n.status === 'published' ? 'withdrawn' : 'published'}">${n.status === 'published' ? '撤下公告' : '发布公告'}</button>` : ''}</div></article>`).join('') || '<div class="card empty-state">没有符合条件的公告</div>';
    page.querySelector('[data-update-create]').hidden = !manage();
    const count = notes.filter(n => n.status === 'published' && !n.read).length;
    document.getElementById('updateUnreadBadge').textContent = count ? String(count) : '';
    const banner = document.getElementById('updateDashboardBanner');
    banner.querySelector('span').textContent = count ? `有 ${count} 条未读更新公告，可查看版本变化和使用说明。` : '更新公告已全部阅读，可随时查看历史版本。';
  }
  window.loadUpdates = async function () {
    const page = document.getElementById('page-updates');
    page.querySelector('[data-update-list]').textContent = '正在加载更新公告…';
    const result = await apiGet('/api/updates' + (manage() ? '?manage=1' : ''));
    if (!result.success) {
      page.querySelector('[data-update-list]').textContent = result.message || '加载失败，请重试';
      document.getElementById('updateDashboardBanner').querySelector('span').textContent = '更新公告暂时无法加载';
      return;
    }
    notes = result.data || []; render();
  };
  function create() {
    showModal('起草更新公告', '<div class="form-group"><label>版本</label><input id="updateVersion" maxlength="30" value="V2.2"></div><div class="form-group"><label>标题</label><input id="updateTitle" maxlength="120"></div><div class="form-group"><label>范围</label><select id="updateScope"><option>官网与内网</option><option>官网</option><option>内网</option></select></div><div class="form-group"><label>更新内容</label><textarea id="updateContent" maxlength="12000" rows="6"></textarea></div><div class="form-group"><label>依据来源</label><textarea id="updateSource" maxlength="1000" placeholder="提交记录、验收记录或制度文件"></textarea></div><p>保存为草稿，须由社长发布后成员才能看到。</p>', async () => {
      const button = document.getElementById('modalConfirmBtn'); button.disabled = true;
      try {
        const result = await apiPost('/api/updates/create', {version: document.getElementById('updateVersion').value, title: document.getElementById('updateTitle').value, scope: document.getElementById('updateScope').value, content: document.getElementById('updateContent').value, source: document.getElementById('updateSource').value});
        if (!result.success) { alert(result.message || '保存失败'); return false; }
        await loadUpdates(); return true;
      } finally { button.disabled = false; }
    });
  }
  function init() {
    const page = document.getElementById('page-updates');
    if (!page) return;
    page.querySelectorAll('input, select').forEach(el => el.addEventListener('input', render));
    page.querySelector('[data-update-create]').addEventListener('click', create);
    page.querySelector('[data-update-refresh]').addEventListener('click', loadUpdates);
    page.addEventListener('click', async event => {
      const button = event.target.closest('[data-read], [data-transition]');
      if (!button || busy) return;
      if (button.dataset.transition && !confirm(button.dataset.status === 'published' ? '发布后全体成员可见，确认发布？' : '撤下后成员将无法查看，确认撤下？')) return;
      busy = true; button.disabled = true;
      try {
        const result = await apiPost(button.dataset.read ? '/api/updates/read' : '/api/updates/transition', {id: button.dataset.read || button.dataset.transition, status: button.dataset.status});
        if (!result.success) alert(result.message || '操作失败');
        else await loadUpdates();
      } finally { busy = false; button.disabled = false; }
    });
    const app = document.getElementById('mainApp');
    new MutationObserver(() => {
      if (app.style.display !== 'none' && currentUser) {
        if (new URLSearchParams(location.search).get('view') === 'updates') switchPage('updates', document.querySelector('[onclick*=updates]'));
        else loadUpdates();
      }
    }).observe(app, {attributes: true, attributeFilter: ['style']});
    if (app.style.display !== 'none' && currentUser) loadUpdates();
  }
  document.addEventListener('DOMContentLoaded', init);
})();
