(function () {
  'use strict';
  const q = (selector, root = document) => root.querySelector(selector);
  const qa = (selector, root = document) => Array.from(root.querySelectorAll(selector));
  const esc = (value) => String(value == null ? '' : value).replace(/[&<>"']/g, (ch) => ({ '&':'&amp;', '<':'&lt;', '>':'&gt;', '"':'&quot;', "'":'&#39;' }[ch]));

  function groupNavigation() {
    const nav = q('.nav');
    if (!nav || nav.querySelector('.nav-section-title')) return;
    const groups = [
      ['WORKSPACE', ['dashboard','projects','competitions','tickets','tasks','mentors','notifications','decisions','members','points','mall']],
      ['INSIGHT & AI', ['analytics','business','v151','knowledge','ai','reports']],
      ['SYSTEM', ['audit','backup']]
    ];
    groups.forEach(([label, pages]) => {
      const items = qa('.nav-item', nav).filter((item) => pages.some((page) => (item.getAttribute('onclick') || '').includes("'" + page + "'")));
      if (!items.length) return;
      const heading = document.createElement('div'); heading.className = 'nav-section-title'; heading.textContent = label;
      items[0].before(heading);
    });
  }

  function addDashboardHero() {
    const page = q('#page-dashboard');
    if (!page || q('.v2-dashboard-hero', page)) return;
    const date = new Intl.DateTimeFormat('zh-CN', { weekday: 'long', day: '2-digit', month: '2-digit', year: 'numeric' }).format(new Date()).toUpperCase();
    const hero = document.createElement('section');
    hero.className = 'v2-dashboard-hero';
    hero.innerHTML = '<div class="v2-dashboard-copy"><div class="v2-dashboard-date">' + esc(date) + '</div><h2>今天，先把重要的事推进。</h2><p>欢迎回到 Winner Commons治理工作台。项目、赛事、任务与管理层决策，集中在这里形成清晰的推进路径。</p></div><div class="v2-dashboard-signal"><small>小Win / AI CONTEXT</small><strong>READY_</strong><span>已同步项目、赛事与待办上下文</span><div class="v2-dashboard-word">WIN</div></div>';
    page.insertBefore(hero, page.firstChild);
  }

  function addPageHead(pageSelector, kicker, actions) {
    const page = q(pageSelector); if (!page || q('.v2-page-head', page)) return;
    const first = page.firstElementChild; if (!first) return;
    const title = q('h3', first) || q('h2', first); if (!title) return;
    const head = document.createElement('div'); head.className = 'v2-page-head';
    const left = document.createElement('div'); left.innerHTML = '<div class="v2-page-kicker">' + kicker + '</div>';
    left.appendChild(title); const right = document.createElement('div'); right.className = 'v2-page-actions';
    actions.forEach((action) => { const button = document.createElement('button'); button.className = action.className || 'btn btn-primary'; if (pageSelector === '#page-projects') button.dataset.projectManage = ''; if (pageSelector === '#page-competitions') button.dataset.competitionManage = ''; button.textContent = action.label; if (action.onclick) button.setAttribute('onclick', action.onclick); right.appendChild(button); });
    head.append(left, right); first.replaceWith(head);
  }

  function parseProjectCsv(text) {
    const rows = String(text || '').split(/\r?\n/).map((line) => line.split(',').map((cell) => cell.trim().replace(/^"|"$/g, ''))).filter((row) => row.some(Boolean));
    if (rows.length < 2) return [];
    const headers = rows.shift().map((header) => ({ name: 'name', 项目名称: 'name', project_name: 'name', sole_leader: 'sole_leader', 负责人: 'sole_leader', goal: 'goal', 项目目标: 'goal', deliverables: 'deliverables', 可验收交付物: 'deliverables' }[header] || header));
    return rows.map((row) => Object.fromEntries(headers.map((header, index) => [header, row[index] || '']))).filter((row) => row.name);
  }

  function openProjectImport() {
    const input = document.createElement('input'); input.type = 'file'; input.accept = '.csv,text/csv';
    input.addEventListener('change', () => { const file = input.files?.[0]; if (!file) return; const reader = new FileReader(); reader.onload = () => { const rows = parseProjectCsv(reader.result); if (!rows.length) { alert('没有读到有效项目记录，请检查 CSV 表头和内容'); return; } showModal('导入项目预览', '<p>即将导入 <strong>' + rows.length + '</strong> 个项目。确认后将逐条写入项目库。</p><div class="table-wrap"><table><thead><tr><th>项目名称</th><th>负责人</th><th>目标</th></tr></thead><tbody>' + rows.slice(0, 8).map((row) => '<tr><td>' + escapeHtml(row.name) + '</td><td>' + escapeHtml(row.sole_leader || '待分配') + '</td><td>' + escapeHtml(row.goal || '-') + '</td></tr>').join('') + '</tbody></table></div>' + (rows.length > 8 ? '<p>仅预览前 8 条，确认后全部导入。</p>' : ''), async () => { let success = 0; for (const row of rows) { const result = await apiPost('/api/project/create', row); if (result.success) success += 1; } alert('已导入 ' + success + ' / ' + rows.length + ' 个项目'); loadProjects(); return true; }); }; reader.readAsText(file, 'utf-8'); }); input.click();
  }

  function addProjectToolbar() {
    const page = q('#page-projects'); if (!page || q('.v2-project-tabs', page)) return;
    const tabs = document.createElement('div'); tabs.className = 'v2-project-tabs'; tabs.innerHTML = '<button class="v2-project-tab active" data-project-filter="all">全部项目</button><button class="v2-project-tab" data-project-filter="progress">进行中</button><button class="v2-project-tab" data-project-filter="pending">待立项</button><button class="v2-project-tab" data-project-filter="archived">已归档</button>';
    const toolbar = document.createElement('div'); toolbar.className = 'v2-project-toolbar'; toolbar.innerHTML = '<select aria-label="负责人筛选" data-project-owner><option value="">所有负责人</option></select><select aria-label="项目排序" data-project-sort><option value="default">默认排序</option><option value="updated">最近更新</option><option value="progress">推进进度</option></select><input type="search" data-project-search placeholder="搜索项目名称…" aria-label="搜索项目名称">';
    const head = q('.v2-page-head', page); if (head) head.after(tabs, toolbar); else { page.insertBefore(tabs, page.firstElementChild?.nextElementSibling || null); page.insertBefore(toolbar, tabs.nextSibling); }
    qa('[data-project-filter]', tabs).forEach((tab) => tab.addEventListener('click', () => { qa('[data-project-filter]', tabs).forEach((item) => item.classList.remove('active')); tab.classList.add('active'); filterProjectCards(); }));
    q('[data-project-owner]', toolbar).addEventListener('change', filterProjectCards); q('[data-project-sort]', toolbar).addEventListener('change', filterProjectCards); q('[data-project-search]', toolbar).addEventListener('input', filterProjectCards);
  }

  function filterProjectCards() {
    const page = q('#page-projects'); const grid = q('.v2-project-grid', page); if (!grid) return;
    const mode = q('[data-project-filter].active', page)?.dataset.projectFilter || 'all'; const owner = q('[data-project-owner]', page)?.value || ''; const query = (q('[data-project-search]', page)?.value || '').trim().toLowerCase(); const sort = q('[data-project-sort]', page)?.value || 'default';
    const cards = qa('.v2-project-card', grid); cards.forEach((card) => { const status = card.dataset.status || ''; const matchesMode = mode === 'all' || (mode === 'progress' && /进行中|活跃/.test(status)) || (mode === 'pending' && /待|储备/.test(status)) || (mode === 'archived' && /完成|归档|终止/.test(status)); const matchesOwner = !owner || card.dataset.owner === owner; const matchesQuery = !query || card.textContent.toLowerCase().includes(query); card.hidden = !(matchesMode && matchesOwner && matchesQuery); });
    if (sort === 'progress') cards.sort((a,b) => Number(b.dataset.progress || 0) - Number(a.dataset.progress || 0)).forEach((card) => grid.appendChild(card));
  }

  function renderProjectCards() {
    const page = q('#page-projects'); const table = q('#projectsTable'); if (!page || !table || !table.rows.length || table.rows[0].cells.length < 5) return;
    let grid = q('.v2-project-grid', page); if (!grid) { grid = document.createElement('div'); grid.className = 'v2-project-grid'; table.closest('.card').after(grid); }
    const rows = Array.from(table.rows).filter((row) => row.cells.length >= 5 && !row.classList.contains('loading')); if (!rows.length) return;
    const owners = new Set();
    grid.innerHTML = rows.map((row) => { const cells = Array.from(row.cells); const title = cells[0].textContent.trim(); const owner = cells[1].textContent.trim(); const status = cells[2].textContent.trim(); const lightText = cells[3].textContent.trim(); const progress = (cells[4].textContent.match(/\d+/) || ['0'])[0]; const light = /红|风险|阻塞/.test(lightText) ? 'red' : /黄|关注|临近/.test(lightText) ? 'yellow' : /绿|正常|良好/.test(lightText) ? 'green' : 'blue'; if (owner && owner !== '待补充') owners.add(owner); return '<article class="v2-project-card" data-light="' + light + '" data-status="' + esc(status) + '" data-owner="' + esc(owner) + '" data-progress="' + esc(progress) + '"><div><span class="tag">' + esc(status || lightText || '进行中') + '</span><h4>' + esc(title) + '</h4><p>负责人：' + esc(owner || '待分配') + '</p><div class="v2-project-meta"><span>推进进度</span><span>' + esc(progress) + '%</span></div><div class="v2-progress"><i style="width:' + Math.min(100, Number(progress)) + '%"></i></div></div><div class="v2-project-actions">' + (cells[5]?.innerHTML || '<button class="btn btn-sm">查看</button>') + '</div></article>'; }).join('');
    const ownerSelect = q('[data-project-owner]', page); if (ownerSelect) { const current = ownerSelect.value; ownerSelect.innerHTML = '<option value="">所有负责人</option>' + Array.from(owners).sort().map((owner) => '<option value="' + esc(owner) + '">' + esc(owner) + '</option>').join(''); ownerSelect.value = current; }
    table.closest('.card').classList.add('v2-project-table-fallback'); filterProjectCards();
  }
  function enhanceAvatar() {
    const profile = q('#page-profile'); if (!profile || q('.v2-avatar-editor', profile)) return;
    const card = profile.querySelector('.card'); if (!card) return;
    const block = document.createElement('div'); block.className = 'v2-avatar-editor'; block.innerHTML = '<div class="v2-avatar-preview" id="v2AvatarPreview">W</div><div><strong>个人头像</strong><small>头像会显示在右上角，并可用于对外展示的成员信息。</small><input id="v2AvatarInput" type="file" accept="image/png,image/jpeg,image/webp" style="margin-top:8px"><label style="display:block;margin-top:7px;font-size:12px"><input id="v2AvatarPublic" type="checkbox" checked> 对外展示头像</label></div>';
    const heading = card.querySelector('h3'); if (heading) heading.after(block); else card.prepend(block);
    q('#v2AvatarInput', block).addEventListener('change', (event) => { const file = event.target.files?.[0]; if (!file || file.size > 400 * 1024) { alert('头像请使用 400KB 以内的图片'); return; } const reader = new FileReader(); reader.onload = () => { window.__winnerAvatar = reader.result; q('#v2AvatarPreview').innerHTML = '<img src="' + reader.result + '" alt="头像预览">'; }; reader.readAsDataURL(file); });
  }

  function wrapProfileSave() {
    if (window.__v2ProfileWrapped || typeof window.saveProfile !== 'function') return;
    const original = window.saveProfile; window.saveProfile = async function () { await original(); if (!window.__winnerAvatar || !window.apiPost) return; const publicAvatar = q('#v2AvatarPublic')?.checked !== false; const result = await window.apiPost('/api/user/profile', { avatar: publicAvatar ? window.__winnerAvatar : '' }); if (result?.success && typeof currentUser !== 'undefined' && currentUser) { currentUser.avatar = publicAvatar ? window.__winnerAvatar : ''; updateHeaderAvatar(); } }; window.__v2ProfileWrapped = true;
  }

  function wrapUserInfoUpdate() { if (window.__v2UserInfoWrapped || typeof window.updateUserInfo !== 'function') return; const original = window.updateUserInfo; window.updateUserInfo = function () { original(); updateHeaderAvatar(); }; window.__v2UserInfoWrapped = true; }

  function updateHeaderAvatar() { const user = typeof currentUser !== 'undefined' ? currentUser : null; const box = q('.user-info'); if (!box || !user) return; let avatar = q('.header-avatar', box); if (!avatar) { avatar = document.createElement('span'); avatar.className = 'header-avatar'; const badge = q('#userBadge', box); if (badge) badge.before(avatar); } avatar.innerHTML = user.avatar ? '<img src="' + user.avatar + '" alt="头像">' : esc((user.name || user.username || 'W').slice(0, 1)); }

  function init() {
    groupNavigation(); addDashboardHero(); window.openProjectImport = openProjectImport; addPageHead('#page-projects', 'WORKSPACE / PROJECTS', [{ label: '↥ 导入项目', className: 'btn btn-gray', onclick: 'openProjectImport()' }, { label: '+ 新建项目', className: 'btn btn-primary', onclick: 'showCreateProjectModal()' }]); addProjectToolbar(); addPageHead('#page-competitions', 'WORKSPACE / COMPETITIONS', [{ label: '添加比赛', className: 'btn btn-primary btn-sm', onclick: 'showCreateCompetitionModal()' }]); renderProjectCards(); enhanceAvatar(); wrapProfileSave(); wrapUserInfoUpdate(); updateHeaderAvatar();
    const table = q('#projectsTable'); if (table) new MutationObserver(renderProjectCards).observe(table, { childList: true, subtree: true });
  }
  if (document.readyState === 'loading') document.addEventListener('DOMContentLoaded', init); else init();
})();
